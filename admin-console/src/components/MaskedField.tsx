import { useState, useEffect, useCallback } from 'react'
import { Eye, EyeOff, Lock } from 'lucide-react'

interface MaskedFieldProps {
  value: string
  maskChar?: string
  revealDuration?: number // seconds, default 300 (5min)
  onReveal?: () => void
  disabled?: boolean
}

/**
 * MaskedField with explicit reveal flow (RP-C3).
 * Click eye → confirm dialog → countdown → auto-mask.
 */
export default function MaskedField({
  value,
  maskChar = '*',
  revealDuration = 300,
  onReveal,
  disabled = false,
}: MaskedFieldProps) {
  const [revealed, setRevealed] = useState(false)
  const [remaining, setRemaining] = useState(0)
  const [showConfirm, setShowConfirm] = useState(false)

  const mask = (str: string) => {
    if (str.length <= 4) return maskChar.repeat(str.length)
    return str.slice(0, 2) + maskChar.repeat(str.length - 4) + str.slice(-2)
  }

  const startReveal = useCallback(() => {
    setRevealed(true)
    setRemaining(revealDuration)
    onReveal?.()
  }, [revealDuration, onReveal])

  useEffect(() => {
    if (!revealed || remaining <= 0) return
    const timer = setInterval(() => {
      setRemaining((prev) => {
        if (prev <= 1) {
          setRevealed(false)
          clearInterval(timer)
          return 0
        }
        return prev - 1
      })
    }, 1000)
    return () => clearInterval(timer)
  }, [revealed, remaining])

  const handleEyeClick = () => {
    if (disabled) return
    if (revealed) {
      setRevealed(false)
      setRemaining(0)
      return
    }
    setShowConfirm(true)
  }

  const confirmReveal = () => {
    setShowConfirm(false)
    startReveal()
  }

  const formatTime = (sec: number) => {
    const m = Math.floor(sec / 60)
    const s = sec % 60
    return `${m}:${s.toString().padStart(2, '0')}`
  }

  return (
    <span className="inline-flex items-center gap-2">
      <span className={`font-mono ${revealed ? 'text-slate-900' : 'text-slate-500'}`}>
        {revealed ? value : mask(value)}
      </span>
      <button
        onClick={handleEyeClick}
        disabled={disabled}
        className="p-0.5 rounded hover:bg-slate-100 disabled:opacity-30 transition-colors"
        title={revealed ? 'Mask' : 'Reveal'}
      >
        {revealed ? <EyeOff className="w-3.5 h-3.5 text-slate-500" /> : <Eye className="w-3.5 h-3.5 text-slate-400" />}
      </button>
      {revealed && remaining > 0 && (
        <span className="text-[10px] text-amber-600 bg-amber-50 px-1.5 py-0.5 rounded">
          {formatTime(remaining)}
        </span>
      )}

      {showConfirm && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/40">
          <div className="bg-white rounded-xl shadow-lg w-80 p-5 space-y-4">
            <div className="flex items-center gap-2 text-slate-800">
              <Lock className="w-5 h-5 text-primary-600" />
              <h3 className="font-semibold text-sm">Reveal Sensitive Data</h3>
            </div>
            <p className="text-xs text-slate-500">
              This action requires confirmation. The data will be visible for 5 minutes and this access will be logged.
            </p>
            <div className="flex gap-2 justify-end">
              <button
                onClick={() => setShowConfirm(false)}
                className="px-3 py-1.5 rounded-lg text-xs font-medium text-slate-600 hover:bg-slate-50 border border-slate-200"
              >
                Cancel
              </button>
              <button
                onClick={confirmReveal}
                className="px-3 py-1.5 rounded-lg text-xs font-medium text-white bg-primary-600 hover:bg-primary-700"
              >
                Confirm
              </button>
            </div>
          </div>
        </div>
      )}
    </span>
  )
}
