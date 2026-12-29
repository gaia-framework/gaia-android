// Explicitly selected disposable emulator only. Credentials stay on the host.
import { execFile, execFileSync } from 'node:child_process';
import { once } from 'node:events';
import { readFileSync } from 'node:fs';
import { createServer, type Socket } from 'node:net';
import { fileURLToPath } from 'node:url';
import { promisify } from 'node:util';
import { createBridge, parseConfiguration } from './session-bridge.mts';

const apk = fileURLToPath(new URL(
  '../../feature/code/build/outputs/apk/androidTest/debug/code-debug-androidTest.apk',
  import.meta.url,
));

function serve(socket: Socket, exchange: (request: unknown) => Promise<string>): void {
  socket.setTimeout(60_000, () => socket.destroy());
  socket.on('error', () => socket.destroy());
  socket.setEncoding('utf8');

  let data = '';
  socket.on('data', (chunk: string) => {
    data += chunk;
    if (data.length > 16_384) {
      socket.destroy();
      return;
    }
    if (!data.endsWith('\n')) return;

    socket.pause();
    Promise.resolve()
      .then(() => exchange(JSON.parse(data)))
      .then(result => socket.end(result), () => socket.end('400\n{}'));
  });
}

async function smoke(serial: string, configFile: string, mutate: boolean): Promise<void> {
  const config = parseConfiguration(readFileSync(configFile, 'utf8'));
  const bridge = createBridge(config, mutate);
  const adb = (...args: string[]) =>
    execFileSync('adb', ['-s', serial, ...args], { stdio: 'pipe', encoding: 'utf8' });

  if (!adb('emu', 'avd', 'name').startsWith('GaiaCode')) throw new Error('Expected a disposable GaiaCode AVD');
  adb('install', '-r', apk);

  const local = 'localabstract:' + bridge.nonce;
  const server = createServer(socket => serve(socket, bridge.exchange)).listen(0, '127.0.0.1');
  await once(server, 'listening');

  let reversed = false;
  try {
    const address = server.address();
    if (!address || typeof address === 'string') throw new Error('Missing local QA port');
    adb('reverse', '--no-rebind', local, 'tcp:' + address.port);
    reversed = true;

    const args = [
      '-s', serial, 'shell', 'am', 'instrument', '-w',
      '-e', 'class', 'com.gaiaframework.gaia.feature.code.CodeServerSmokeTest',
      '-e', 'codeBridge', bridge.nonce, '-e', 'codeMutation', String(mutate),
      'com.gaiaframework.gaia.feature.code.test/androidx.test.runner.AndroidJUnitRunner',
    ];
    const { stdout } = await promisify(execFile)('adb', args, { timeout: 210_000 });
    if (!stdout.includes('OK (1 test)') || !bridge.submittedAll()) throw new Error('Unexpected result');
    console.log('Passed Android session review' + (mutate ? ', comment and rerun.' : '.'));
  } finally {
    server.close();
    if (reversed) adb('reverse', '--remove', local);
  }
}

const [serial, configFile, flag, ...extra] = process.argv.slice(2);
if (!serial || !/^emulator-[0-9]+$/.test(serial) || !configFile ||
    (flag !== undefined && flag !== '--mutate') || extra.length) {
  console.error('Expected emulator serial and a local QA JSON file, optionally --mutate');
  process.exitCode = 1;
} else {
  try {
    await smoke(serial, configFile, flag === '--mutate');
  } catch {
    // Never include configuration values, request bodies or instrumentation output.
    console.error('Code device smoke failed. Confirm the pilot, disposable emulator, QA permissions and test APK.');
    process.exitCode = 1;
  }
}
