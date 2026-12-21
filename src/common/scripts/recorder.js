// 后台常驻分段录音服务
// 说明：REDMI Watch 6 官方支持明细中 system.record 标注为“不支持”，
// 本模块在调用失败时向上层抛出明确错误（code 402/202 等），由页面提示。
import record from '@system.record'
import file from '@system.file'
import resident from '@system.resident'
import { loadChunks, saveChunks, getState, setState, toast } from '../../app.ux'

const CHUNK_MS = 60000          // 每片 60 秒
const REC_DIR = 'internal://files/wm/'
const SAMPLE_RATE = 16000
const CHANNELS = 1
const BITRATE = 16000           // opus 16kbps，约 7MB/小时
const MAX_CHUNKS = 240          // 约 4 小时/天，防止写满 512MB

let timer = null
let stopping = false
let starting = false
let seq = 0

function nowSec () { return Math.floor(Date.now() / 1000) }

function pad (n) { return n < 10 ? '0' + n : '' + n }

function stamp () {
  const d = new Date()
  return '' + d.getFullYear() + pad(d.getMonth() + 1) + pad(d.getDate()) +
    '-' + pad(d.getHours()) + pad(d.getMinutes()) + pad(d.getSeconds())
}

function tick () {
  const s = getState()
  if (s.recording) setState({ elapsed: s.elapsed + 1 })
}

function startResident () {
  try {
    resident.start({ desc: '腕记正在录音' })
  } catch (e) {
    console.warn('resident.start fail', e)
  }
}

function stopResident () {
  try { resident.stop() } catch (e) {}
}

function startTimer () {
  if (timer) clearInterval(timer)
  timer = setInterval(tick, 1000)
}

function stopTimer () {
  if (timer) { clearInterval(timer); timer = null }
}

function moveChunk (srcUri, name) {
  return new Promise(resolve => {
    const dst = REC_DIR + name
    file.move({
      srcUri: srcUri,
      dstUri: dst,
      success: () => resolve({ ok: true, uri: dst }),
      fail: (data, code) => {
        console.warn('file.move fail', code, data)
        // 兜底：移动失败时保留缓存 uri
        resolve({ ok: true, uri: srcUri, fallback: true })
      }
    })
  })
}

async function persistChunk (srcUri) {
  const list = await loadChunks()
  const id = Date.now() + '-' + (seq++)
  const name = 'wm-' + stamp() + '-' + id + '.opus'
  const moved = await moveChunk(srcUri, name)
  list.push({
    id: id,
    uri: moved.uri,
    name: name,
    ts: nowSec(),
    duration: Math.round(CHUNK_MS / 1000),
    size: 0,
    sent: false
  })
  while (list.length > MAX_CHUNKS) {
    const old = list.shift()
    deleteFile(old.uri)
  }
  await saveChunks(list)
  const s = getState()
  setState({ chunks: s.chunks + 1 })
}

function deleteFile (uri) {
  if (!uri) return
  try {
    file.delete({ uri: uri, success: () => {}, fail: () => {} })
  } catch (e) {}
}

export function isRecording () {
  return getState().recording
}

export function start () {
  if (starting || isRecording()) return
  starting = true
  stopping = false
  setState({ lastError: '' })

  const opts = {
    duration: CHUNK_MS,
    sampleRate: SAMPLE_RATE,
    numberOfChannels: CHANNELS,
    encodeBitRate: BITRATE,
    format: 'opus',
    success: async data => {
      starting = false
      // 被电话/闹钟打断时也会走 success
      if (!data || !data.uri) {
        finish('录音未返回文件')
        return
      }
      try {
        await persistChunk(data.uri)
      } catch (e) {
        console.error('persist chunk error', e)
      }
      if (stopping) {
        finish('')
        return
      }
      // 未停止则无缝续录下一片
      start()
    },
    fail: (data, code) => {
      starting = false
      stopTimer()
      setState({ recording: false, lastError: '录音不可用: code=' + code })
      stopResident()
      if (code === 205 || code === 402 || code === 202) {
        toast('录音失败(' + code + ')，可能设备不支持录音接口')
      } else {
        toast('录音失败: ' + (data || code))
      }
      console.error('record.start fail', code, data)
    }
  }

  record.start(opts)
  // 进入录音状态（同步置位，供 UI 立即反馈）
  setState({ recording: true })
  startResident()
  startTimer()
}

export function stop () {
  if (!isRecording()) return
  stopping = true
  try {
    record.stop()
  } catch (e) {
    console.warn('record.stop error', e)
  }
  stopTimer()
  setState({ recording: false })
  stopResident()
}

function finish (err) {
  starting = false
  stopTimer()
  stopResident()
  setState({ recording: false, lastError: err || getState().lastError })
  if (err) toast(err)
}

export function removeAll () {
  stop()
  loadChunks().then(list => {
    list.forEach(it => deleteFile(it.uri))
    return saveChunks([])
  }).then(() => setState({ chunks: 0, elapsed: 0 }))
}
