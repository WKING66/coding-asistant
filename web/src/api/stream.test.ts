import { afterEach, describe, expect, it, vi } from 'vitest'
import { postEventStream } from './stream'

describe('postEventStream', () => {
  afterEach(() => vi.restoreAllMocks())

  it('parses SSE events split across response chunks', async () => {
    vi.stubGlobal('localStorage', {
      getItem: vi.fn(() => null),
      setItem: vi.fn(),
      removeItem: vi.fn(),
    })
    const encoder = new TextEncoder()
    const body = new ReadableStream<Uint8Array>({
      start(controller) {
        controller.enqueue(encoder.encode('event: message\ndata: {"delta":"hel'))
        controller.enqueue(encoder.encode('lo"}\n\nevent: done\ndata: {}\n\n'))
        controller.close()
      },
    })
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(body, { status: 200 })))
    const events: string[] = []

    await postEventStream('/chat/stream', {}, {
      onEvent: (event) => events.push(event.event ?? 'message'),
    })

    expect(events).toEqual(['message', 'done'])
  })
})
