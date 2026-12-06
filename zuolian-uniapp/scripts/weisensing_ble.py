"""Local Weisensing BLE diagnostic. Install Bleak to scan; --demo works offline."""

import argparse
import asyncio
import re

HEADER = b"\xa6\x6a"
BASE_SUFFIX = "-0000-1000-8000-00805f9b34fb"


def short_uuid(value):
    return value.lower().removesuffix(BASE_SUFFIX).lstrip("0")


def crc16_usb(data):
    crc = 0xFFFF
    for value in data:
        crc ^= value
        for _ in range(8):
            crc = (crc >> 1) ^ (0xA001 if crc & 1 else 0)
    return crc ^ 0xFFFF


def frame(command, data=b""):
    body = bytes([command]) + data
    return HEADER + (len(body) + 2).to_bytes(2, "big") + body + crc16_usb(body).to_bytes(2, "big")


def wifi_frame(ssid, password):
    for value in (ssid, password):
        if len(value.encode()) > 18 or re.search(r"[\u4e00-\u9fff\s;\x00]", value):
            raise ValueError("Wi-Fi field violates protocol limits")
    if not ssid:
        raise ValueError("Wi-Fi SSID is required")
    return frame(0x88, ssid.encode() + b"\x00;" + password.encode() + b"\x00")


class Frames:
    def __init__(self):
        self.pending = bytearray()

    def feed(self, data):
        self.pending.extend(data)
        while self.pending:
            start = self.pending.find(HEADER)
            if start < 0:
                self.pending[:] = b"\xa6" if self.pending[-1] == 0xA6 else b""
                return
            del self.pending[:start]
            if len(self.pending) < 4:
                return
            length = int.from_bytes(self.pending[2:4], "big")
            if not 3 <= length <= 2048:
                del self.pending[0]
                continue
            end = 4 + length
            if len(self.pending) < end:
                return
            packet = self.pending[4:end]
            del self.pending[:end]
            if crc16_usb(packet[:-2]) == int.from_bytes(packet[-2:], "big"):
                yield packet[0], packet[1:-2]


def advertised_serials(device, advertisement):
    return {
        match.group()
        for name in (device.name, advertisement.local_name)
        if (match := re.search(r"[0-9]{10}", name or ""))
    }


def pick_channels(services):
    ordered = sorted(services, key=lambda svc: short_uuid(svc.uuid) in {"ff", "ff00"}, reverse=True)
    for svc in ordered:
        writers = [c for c in svc.characteristics if {"write", "write-without-response"} & set(c.properties)]
        notifiers = [c for c in svc.characteristics if {"notify", "indicate"} & set(c.properties)]
        if not writers or not notifiers:
            continue
        write = min(writers, key=lambda c: short_uuid(c.uuid) != "ff01")
        notify = min(notifiers, key=lambda c: {"ff01": 0, "ff02": 1}.get(short_uuid(c.uuid), 2))
        known_endpoints = short_uuid(write.uuid) == "ff01" and short_uuid(notify.uuid) in {"ff01", "ff02"}
        if short_uuid(svc.uuid) in {"ff", "ff00"} or known_endpoints:
            return write, notify
    raise RuntimeError("No Weisensing GATT write/notify pair found")


def serial_candidates(data):
    if len(data) < 11 or any(data[index] != 0x3B for index in (2, 5, 10)):
        raise ValueError("Unexpected settings response layout")
    return {f"{int.from_bytes(data[6:10], order):010d}" for order in ("big", "little")}


async def probe(args):
    from bleak import BleakClient, BleakScanner

    found = await BleakScanner.discover(timeout=args.scan_seconds, return_adv=True)
    matches = []
    for device, adv in found.values():
        serials = advertised_serials(device, adv)
        vendor = any(short_uuid(value) in {"ff", "ff00"} for value in adv.service_uuids)
        if serials or vendor:
            matches.append((device, adv.rssi, serials, vendor))
    matches.sort(key=lambda row: (args.serial in row[2], row[3], row[1]), reverse=True)
    print(f"Scanned {len(found)} BLE advertisers; {len(matches)} protocol candidates.")
    for _, rssi, serials, vendor in matches[:20]:
        print(f"SN={','.join(sorted(serials)) or '-'}; vendor service={vendor}; RSSI={rssi} dBm")
    exact = [device for device, _, serials, _ in matches if args.serial in serials]
    if len(exact) != 1:
        print("No unique candidate with the requested serial. No device connected or written.")
        return 2

    async with BleakClient(exact[0], timeout=15, winrt={"use_cached_services": False}) as client:
        print("BLE connected.")
        write, notify = pick_channels(client.services)
        print(f"GATT write={write.uuid}; notify={notify.uuid}")
        parser = Frames()
        reply = asyncio.get_running_loop().create_future()

        def receive(_, data):
            for command, body in parser.feed(data):
                if command == 0x34 and not reply.done():
                    try:
                        # Keep only the serial. The remaining bytes can contain Wi-Fi credentials.
                        reply.set_result(serial_candidates(body))
                    except ValueError as error:
                        reply.set_exception(error)

        await client.start_notify(notify, receive)
        print("GATT notifications subscribed.")
        await client.write_gatt_char(write, frame(0x94, b"\x01"), response="write" in write.properties)
        serials = await asyncio.wait_for(reply, timeout=10)
        if args.serial not in serials:
            print("Valid settings response received, but serial does not match.")
            return 3
        print(f"Valid 0x34 response; verified serial {args.serial}.")
        return 0


def main():
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("--serial", help="10-digit serial from the device label")
    cli.add_argument("--scan-seconds", type=int, default=18)
    cli.add_argument("--demo", action="store_true", help="Validate example frames and fragmented replies offline")
    args = cli.parse_args()
    if args.demo:
        assert crc16_usb(b"123456789") == 0xB4C8
        packet = wifi_frame("SampleWiFi", "SampleKey")
        parser = Frames()
        assert list(parser.feed(packet[:1])) == []
        assert list(parser.feed(packet[1:])) == [(0x88, b"SampleWiFi\x00;SampleKey\x00")]
        code = 1111008013
        body = b"\x00\x01;\x00\x02;" + code.to_bytes(4, "big") + b";"
        assert str(code) in serial_candidates(body)
        print("Offline verification passed. No BLE requests made.")
        return 0
    if not re.fullmatch(r"[0-9]{10}", args.serial or "") or args.scan_seconds < 1:
        cli.error("Provide --serial with 10 digits and a positive scan duration")
    try:
        return asyncio.run(probe(args))
    except TimeoutError:
        print("BLE connection or settings response timed out.")
        return 4
    except (ImportError, RuntimeError, ValueError, OSError) as error:
        print(f"BLE test failed: {type(error).__name__}")
        return 4


if __name__ == "__main__":
    raise SystemExit(main())
