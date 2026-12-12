// Asks e2e/setup/export_blocked.py's helper (host, 127.0.0.1) to unblock the export folder.
// Maestro runs this script on the host, so localhost is the host, not the device.
var r = http.post('http://127.0.0.1:47811/unblock', { body: '' });
if (r.status !== 200) {
  throw new Error('unblock helper answered ' + r.status + ': ' + r.body);
}
output.unblock = r.body;
