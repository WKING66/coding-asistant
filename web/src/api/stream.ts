import { createParser, type EventSourceMessage } from 'eventsource-parser'
import { apiUrl, authHeaders, ApiError } from './http'

export interface StreamHandlers {
  onEvent: (event: EventSourceMessage) => void
  onError?: (error: unknown) => void
}

export async function postEventStream(
  path: string,
  body: unknown,
  handlers: StreamHandlers,
  signal?: AbortSignal,
): Promise<void> {
  // EventSource 只支持 GET 且不能方便地携带 Bearer Token，因此使用 fetch 读取 POST SSE。
  const headers = authHeaders({
    Accept: 'text/event-stream',
    'Content-Type': 'application/json',
  })
  const response = await fetch(apiUrl(path), {
    method: 'POST',
    headers,
    body: JSON.stringify(body),
    signal,
  })

  if (!response.ok || !response.body) {
    throw new ApiError(response.status, 'STREAM_ERROR', `流式请求失败（${response.status}）`)
  }

  const parser = createParser({
    onEvent: handlers.onEvent,
    onError: handlers.onError,
  })
  const reader = response.body.pipeThrough(new TextDecoderStream()).getReader()

  try {
    // parser 保留跨网络分块的半条事件，不能假设一次 read 就是一条 SSE。
    while (true) {
      const { done, value } = await reader.read()
      if (done) break
      parser.feed(value)
    }
  } finally {
    // 正常完成、异常和 AbortController 取消都必须释放 reader 锁。
    reader.releaseLock()
  }
}
