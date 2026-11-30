import React, { useState } from 'react'
import ReactDOM from 'react-dom/client'
import MaskedField from '../../src/components/MaskedField'
import '../../src/index.css'

// Dev-server fixture only; Vite's production entry remains index.html. No customer
// data, authorization or backend logging is represented by this synthetic value.
function Fixture() {
  const [reveals, setReveals] = useState(0)
  return (
    <main className="p-8 space-y-8">
      <h1>MaskedField component fixture — UI only</h1>
      <section aria-label="Default field">
        <MaskedField value="UI-FIXTURE-12345" onReveal={() => setReveals(value => value + 1)} />
      </section>
      <section aria-label="Short field"><MaskedField value="ABCD" /></section>
      <section aria-label="Disabled field"><MaskedField value="UI-FIXTURE-12345" disabled /></section>
      <output aria-label="Local reveal callbacks">{reveals}</output>
    </main>
  )
}

ReactDOM.createRoot(document.getElementById('root')!).render(<Fixture />)
