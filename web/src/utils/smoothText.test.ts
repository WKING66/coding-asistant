import { afterEach, describe, expect, it, vi } from 'vitest'
import { createSmoothTextWriter } from './smoothText'

describe('createSmoothTextWriter', () => {
  afterEach(() => vi.useRealTimers())

  it('reveals a received chunk progressively and flushes all text', async () => {
    vi.useFakeTimers()
    let output = ''
    const writer = createSmoothTextWriter((text) => { output += text })

    writer.append('stream')
    await vi.advanceTimersByTimeAsync(16)
    expect(output.length).toBeGreaterThan(0)
    expect(output).not.toBe('stream')

    const flushed = writer.flush()
    await vi.runAllTimersAsync()
    await flushed
    expect(output).toBe('stream')
  })

  it('does not reveal a large upstream chunk in one frame', async () => {
    vi.useFakeTimers()
    let output = ''
    const writer = createSmoothTextWriter((text) => { output += text })

    writer.append('x'.repeat(1000))
    await vi.advanceTimersByTimeAsync(16)

    expect(output.length).toBeGreaterThan(0)
    expect(output.length).toBeLessThanOrEqual(24)
  })
})
