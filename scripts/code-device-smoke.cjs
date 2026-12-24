// Explicitly selected disposable emulator only. Credentials stay on the host.
// node scripts/code-device-smoke.cjs emulator-5582 ../android-qa.json [--mutate]
const { execFile, execFileSync } = require('node:child_process')
const { randomUUID } = require('node:crypto')
const { readFileSync } = require('node:fs')
const { createServer } = require('node:net')
const { once } = require('node:events')
const { resolve } = require('node:path')
const { promisify } = require('node:util')

const [serial, configFile, flag] = process.argv.slice(2)
const mutate = flag === '--mutate'
if (!/^emulator-[0-9]+$/.test(serial) || !configFile || (flag && !mutate)) {
  throw Error('Expected emulator serial and a local QA JSON file, optionally --mutate')
}

let qa
try {
  qa = JSON.parse(readFileSync(configFile, 'utf8').replace(/^\uFEFF/, ''))
} catch {
  throw Error('Could not read the QA configuration')
}
if (qa?.endpoint !== 'http://127.0.0.1:24562/api/v1' ||
    typeof qa.sessionId !== 'string' || !/^[a-zA-Z0-9_-]+$/.test(qa.sessionId) ||
    typeof qa.token !== 'string' || !qa.token) {
  throw Error('Expected the local pilot endpoint and a disposable Code-scoped QA session')
}

const bridge = 'gaia-code-qa-' + randomUUID()
const session = 'code/sessions/' + qa.sessionId
const reads = new Set(['code/capabilities', 'code/sessions', 'code/projects', session, session + '/freshness'])
const submitted = new Set()

async function exchange({path, body, nonce}) {
  if (nonce !== bridge) throw Error()
  const paged = /^code\/sessions\?cursor=(?:[A-Za-z0-9_.\-*]|%[A-Fa-f0-9]{2})+$/.test(path)
  const write = body !== undefined
  if (write) {
    if (!mutate || path !== session + '/actions') throw Error()
    const {action} = JSON.parse(body)
    if (!['rerun', 'comment'].includes(action) || submitted.has(action)) throw Error()
    submitted.add(action)
  } else if (!reads.has(path) && !paged) throw Error()
  const response = await fetch(qa.endpoint + '/' + path, {
    method: write ? 'POST' : 'GET',
    headers: { Authorization: 'Bearer ' + qa.token, 'Content-Type': 'application/json' },
    redirect: 'error', signal: AbortSignal.timeout(55_000), body
  })
  if (write) console.log(JSON.parse(body).action, response.status)
  if (!response.ok) return response.status + '\n{}'
  const result = await response.json()
  if (path === 'code/projects') {
    result.items = result.items.filter(item => item.sessionId === qa.sessionId)
    result.projects = result.projects.filter(p => result.items.some(i => i.projectId === p.id))
  }
  if (path === 'code/sessions' || paged) result.sessions = result.sessions.filter(item => item.id === qa.sessionId)
  return response.status + '\n' + JSON.stringify(result)
}

function socketHandler(socket) {
  socket.setTimeout(60_000, () => socket.destroy())
  socket.on('error', () => socket.destroy())
  let data = ''
  socket.setEncoding('utf8')
  socket.on('data', chunk => {
    data += chunk
    if (data.length > 16_384) return socket.destroy()
    if (!data.endsWith('\n')) return
    socket.pause()
    Promise.resolve().then(() => exchange(JSON.parse(data))).then(
      result => socket.end(result), () => socket.end('400\n{}')
    )
  })
}

const adb = (...args) => execFileSync('adb', ['-s', serial, ...args], {stdio: 'pipe', encoding: 'utf8'})
async function smoke() {
  if (!adb('emu', 'avd', 'name').startsWith('GaiaCode')) throw Error('Expected a disposable GaiaCode AVD')
  const apk = resolve(__dirname, '../feature/code/build/outputs/apk/androidTest/debug/code-debug-androidTest.apk')
  adb('install', '-r', apk)
  const server = createServer(socketHandler).listen(0, '127.0.0.1')
  await once(server, 'listening')
  const local = 'localabstract:' + bridge
  try {
    adb('reverse', '--no-rebind', local, 'tcp:' + server.address().port)
    const args = ['-s', serial, 'shell', 'am', 'instrument', '-w',
      '-e', 'class', 'com.gaiaframework.gaia.feature.code.CodeServerSmokeTest',
      '-e', 'codeBridge', bridge, '-e', 'codeMutation', String(mutate),
      'com.gaiaframework.gaia.feature.code.test/androidx.test.runner.AndroidJUnitRunner']
    const {stdout} = await promisify(execFile)('adb', args, {timeout: 210_000})
    if (!stdout.includes('OK (1 test)') || (mutate && submitted.size !== 2)) throw Error('Unexpected result')
    console.log('Passed Android session review' + (mutate ? ', comment and rerun.' : '.'))
  } finally {
    server.close()
    adb('reverse', '--remove', local)
  }
}

smoke().catch(() => {
  console.error('Code device smoke failed. Confirm the pilot, disposable emulator, QA permissions and test APK.')
  process.exitCode = 1
})
