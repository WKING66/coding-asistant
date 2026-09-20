export function createSmoothTextWriter(write: (text: string) => void, frameMs = 16) {
  let pending = ''
  let timer: ReturnType<typeof setTimeout> | undefined
  let idleResolvers: Array<() => void> = []

  const resolveIdle = () => {
    idleResolvers.forEach((resolve) => resolve())
    idleResolvers = []
  }

  const tick = () => {
    timer = undefined
    if (!pending) {
      resolveIdle()
      return
    }
    // 小增量逐字显示，大块响应限速追赶；每帧最多 24 字符，避免整段内容瞬间出现。
    const size = Math.max(1, Math.min(24, Math.ceil(pending.length / 24)))
    write(pending.slice(0, size))
    pending = pending.slice(size)
    timer = setTimeout(tick, frameMs)
  }

  return {
    append(text: string) {
      if (!text) return
      pending += text
      if (!timer) timer = setTimeout(tick, frameMs)
    },
    flush() {
      if (!pending && !timer) return Promise.resolve()
      return new Promise<void>((resolve) => idleResolvers.push(resolve))
    },
  }
}
