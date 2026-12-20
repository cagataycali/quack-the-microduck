class Mic extends AudioWorkletProcessor {
  batch = new Float32Array(1024)
  filled = 0

  process(inputs) {
    const samples = inputs[0]?.[0]
    if (samples) {
      for (const sample of samples) {
        this.batch[this.filled++] = sample
        if (this.filled === this.batch.length) {
          this.port.postMessage(this.batch.slice())
          this.filled = 0
        }
      }
    }
    return true
  }
}
registerProcessor('mic', Mic)
