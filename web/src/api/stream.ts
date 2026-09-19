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
    while (true) {
      const { done, value } = await reader.read()
      if (done) break
      parser.feed(value)
    }
  } finally {
    reader.releaseLock()
  }
}
