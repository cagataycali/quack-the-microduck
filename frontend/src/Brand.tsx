import quack from './quack.svg'

// The 8-bit logo, the head of the 3D duck beside QUACK, drawn by scripts/logo.py. Narrow headers crop it
// to the head.
export function Logo() {
  return (
    <span class="logo">
      <img src={quack} width={152} height={32} alt="Quack" />
    </span>
  )
}
