"""Explicit local integration fixture, synthetic MQTT data only; no vendor commands.

Requires IOT_TEST_BASE_URL (loopback only), IOT_TEST_TOKEN, a running monolith,
and its test MySQL/Redis/TDengine. Creates then removes its own test records.
"""
import datetime
import json
import os
import socket
import threading
import time
import urllib.parse
import urllib.request
import uuid

BASE = os.environ["IOT_TEST_BASE_URL"]
assert urllib.parse.urlparse(BASE).hostname in ("localhost", "127.0.0.1")
TOKEN = os.environ["IOT_TEST_TOKEN"]
SUFFIX = uuid.uuid4().hex[:10]
DEVICE = "TP_TEST_" + SUFFIX
REPORT = "TP" + SUFFIX
TOPIC = f"v1/monitor/devices/{DEVICE}/stream"
subscribed = threading.Event()
disconnected = threading.Event()
errors = []


def call(method, path, body=None, tenant="1", expected=0):
    data = None if body is None else json.dumps(body).encode()
    req = urllib.request.Request(BASE + path, data=data, method=method, headers={
        "Authorization": "Bearer " + TOKEN, "tenant-id": tenant,
        "Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=20) as r:
        result = json.load(r)
    if expected is not None:
        assert result["code"] == expected, (path, result.get("code"), result.get("msg"))
    return result if expected is None else result.get("data")


def exact(sock, n):
    data = b""
    while len(data) < n:
        part = sock.recv(n - len(data))
        if not part:
            raise EOFError()
        data += part
    return data


def frame(sock):
    control = exact(sock, 1)[0]
    length, multiplier = 0, 1
    while True:
        b = exact(sock, 1)[0]
        length += (b & 127) * multiplier
        if b < 128:
            return control, exact(sock, length)
        multiplier *= 128


def publish(sock, event):
    topic = TOPIC.encode()
    payload = len(topic).to_bytes(2, "big") + topic + json.dumps(event).encode()
    n, encoded = len(payload), bytearray()
    while True:
        b, n = n % 128, n // 128
        encoded.append(b | (128 if n else 0))
        if not n:
            break
    sock.sendall(b"\x30" + encoded + payload)


server = socket.socket()
server.bind(("127.0.0.1", 0))
server.listen()
server.settimeout(50)
port = server.getsockname()[1]


def broker():
    try:
        conn, _ = server.accept()
        with conn:
            conn.settimeout(35)
            kind, connect_packet = frame(conn)
            assert kind >> 4 == 1
            assert b"synthetic-test-password" in connect_packet, "Saved/unchanged password was not decrypted correctly"
            conn.sendall(b"\x20\x02\x00\x00")
            kind, packet = frame(conn)
            assert kind >> 4 == 8
            length = int.from_bytes(packet[2:4], "big")
            assert packet[4:4 + length].decode() == TOPIC
            conn.sendall(b"\x90\x03" + packet[:2] + b"\x01")
            subscribed.set()
            # Identity mismatch must not create another device.
            publish(conn, dict(deviceId="UNAUTHORIZED", reportId=REPORT,
                               timestamp=int(time.time() * 1000), msgType="VITAL_DATA",
                               payload=dict(heartRate=999, breathRate=999)))
            for hr in (70.5, 71.5, 72.5):
                publish(conn, dict(deviceId=DEVICE, reportId=REPORT,
                                   timestamp=int(time.time() * 1000), msgType="VITAL_DATA",
                                   payload=dict(heartRate=hr, breathRate=17.5)))
                time.sleep(0.7)
            for state in (3, 4):
                publish(conn, dict(deviceId=DEVICE, reportId=REPORT,
                                   timestamp=int(time.time() * 1000), msgType="DEVICE_STATE",
                                   payload=dict(state=state)))
                time.sleep(0.7)
            while True:
                kind, _ = frame(conn)
                if kind >> 4 == 12:
                    conn.sendall(b"\xd0\x00")
                if kind >> 4 == 14:
                    break
    except EOFError:
        pass
    except Exception as e:
        errors.append(type(e).__name__ + ":" + str(e))
    finally:
        disconnected.set()


thread = threading.Thread(target=broker, daemon=True)
thread.start()
connection_id = product_id = device_id = None
begin = datetime.datetime.now() - datetime.timedelta(seconds=5)
config = dict(name="集成测试-" + SUFFIX, adapterType="zhongwuyun",
              brokerUri=f"tcp://127.0.0.1:{port}", username="test",
              password="synthetic-test-password", deviceIds=DEVICE, status=0)
try:
    connection_id = call("POST", "/admin-api/iot/third-party-connection/create", config)
    listed = call("GET", "/admin-api/iot/third-party-connection/list")
    row = next(x for x in listed if x["id"] == connection_id)
    assert "password" not in row and "passwordEncrypted" not in row
    assert row["hasPassword"]
    print("PASS credential redaction")
    other = call("GET", "/admin-api/iot/third-party-connection/list", tenant="2", expected=None)
    assert other["code"] != 0 or not any(x["id"] == connection_id for x in other["data"])
    print("PASS tenant isolation")
    config.update(id=connection_id, password="", remark="密码留空保持原值")
    call("PUT", "/admin-api/iot/third-party-connection/update", config)
    categories = call("GET", "/admin-api/iot/product-category/simple-list")
    assert categories, "A product category must exist"
    product = dict(name="三方测试-" + SUFFIX, productKey="TP" + SUFFIX,
                   categoryId=next(c["id"] for c in categories if c["name"] == "健康评估垫"), deviceType=3,
                   thirdPartyConnectionId=connection_id, protocolType="mqtt",
                   serializeType="json", registerEnabled=False)
    product_id = call("POST", "/admin-api/iot/product/create", product)
    models = call("GET", f"/admin-api/iot/thing-model/list?productId={product_id}")
    assert len(models) == 8
    time.sleep(4)
    assert not subscribed.is_set(), "Unpublished product must not collect"
    print("PASS automatic 8-field model and unpublished state")
    duplicate = dict(product, name="duplicate", productKey="DUP" + SUFFIX)
    assert call("POST", "/admin-api/iot/product/create", duplicate, expected=None)["code"] != 0
    assert call("DELETE", f"/admin-api/iot/third-party-connection/delete?id={connection_id}", expected=None)["code"] != 0
    print("PASS exclusive binding and referenced deletion protection")
    call("PUT", f"/admin-api/iot/product/update-status?id={product_id}&status=1")
    assert subscribed.wait(30), "Collector did not subscribe"
    latest = {}
    for _ in range(40):
        page = call("GET", f"/admin-api/iot/device/page?pageNo=1&pageSize=10&productId={product_id}")
        assert len(page["list"]) <= 1, "Unscoped device was created"
        if page["list"]:
            device_id = page["list"][0]["id"]
            attrs = call("GET", f"/admin-api/iot/device/property/get-latest?deviceId={device_id}")
            latest = {x["identifier"]: x["value"] for x in attrs}
            if float(latest.get("heartRate", 0)) == 72.5 and latest.get("inBed") in (1, True, "1"):
                break
        time.sleep(0.5)
    assert float(latest.get("heartRate", 0)) == 72.5, latest
    assert float(latest["breathRate"]) == 17.5 and latest["inBed"] in (1, True, "1")
    assert int(latest["vendorState"]) == 4 and latest["reportId"] == REPORT
    print("PASS automatic device registration, vital and bed-state latest values")
    end = datetime.datetime.now() + datetime.timedelta(seconds=5)
    params = urllib.parse.urlencode(dict(deviceId=device_id, identifier="heartRate"))
    params += "&" + urllib.parse.urlencode([
        ("times", begin.strftime("%Y-%m-%d %H:%M:%S")),
        ("times", end.strftime("%Y-%m-%d %H:%M:%S"))])
    history = call("GET", "/admin-api/iot/device/property/history-list?" + params)
    assert len(history) == 3, history
    print("PASS TDengine history: 3 synthetic samples")
    config["status"] = 1
    call("PUT", "/admin-api/iot/third-party-connection/update", config)
    assert disconnected.wait(15), "Disabling did not stop MQTT"
    assert not errors, errors
    print("PASS disable disconnect")
finally:
    if product_id:
        call("PUT", f"/admin-api/iot/product/update-status?id={product_id}&status=0")
        if device_id:
            call("DELETE", f"/admin-api/iot/device/delete?id={device_id}")
        call("DELETE", f"/admin-api/iot/product/delete?id={product_id}")
    if connection_id:
        call("DELETE", f"/admin-api/iot/third-party-connection/delete?id={connection_id}")
    server.close()
    print("Test records removed")
