// Merge backend-owned subjects (including those without devices) with authorized device groups.
// Group by stable ID, never by a family nickname; shared subjects are visible but not editable.
export function buildGuardPeople(devices = [], ownedSubjects = []) {
  const groups = new Map();
  for (const subject of ownedSubjects) {
    if (subject.subjectId == null || subject.subjectId === '') continue;
    const id = String(subject.subjectId);
    groups.set(id, { key: id, name: subject.name || '守护对象', hubDeviceId: subject.hubDeviceId ?? null, canManage: true, devices: [] });
  }
  for (const device of devices) {
    if (device.subjectId == null || device.subjectId === '') continue;
    const id = String(device.subjectId);
    if (!groups.has(id)) groups.set(id, { key: id, name: device.subject || '守护对象', canManage: false, devices: [] });
    groups.get(id).devices.push(device);
  }
  return [...groups.values()];
}
