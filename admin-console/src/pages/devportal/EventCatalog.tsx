import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Zap, Copy, Check } from 'lucide-react'
import { eventSchemas } from '@/data/apiData'
import Badge from '@/components/ui/Badge'
import Card from '@/components/ui/Card'

export default function EventCatalog() {
  const { t } = useTranslation()
  const [selectedEvent, setSelectedEvent] = useState(eventSchemas[0])
  const [copied, setCopied] = useState(false)
  const [search, setSearch] = useState('')

  const filtered = eventSchemas.filter(
    (e) =>
      e.name.toLowerCase().includes(search.toLowerCase()) ||
      e.ceType.toLowerCase().includes(search.toLowerCase())
  )

  const copyExample = () => {
    navigator.clipboard.writeText(selectedEvent.example)
    setCopied(true)
    setTimeout(() => setCopied(false), 2000)
  }

  return (
    <div className="flex h-[calc(100vh-140px)] gap-4">
      {/* Left sidebar */}
      <div className="w-[320px] flex-shrink-0 flex flex-col bg-white rounded-xl border border-slate-200 overflow-hidden">
        <div className="p-3 border-b border-slate-100">
          <input
            type="text"
            placeholder={t('devportal.searchEvents')}
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            className="w-full px-3 py-2 text-sm rounded-lg border border-slate-300 focus:outline-none focus:ring-2 focus:ring-primary-500"
          />
        </div>
        <div className="flex-1 overflow-y-auto">
          {filtered.map((evt) => (
            <button
              key={evt.name}
              onClick={() => { setSelectedEvent(evt); setCopied(false) }}
              className={`w-full text-left px-4 py-3 border-b border-slate-100 hover:bg-slate-50 transition-colors ${
                selectedEvent.name === evt.name ? 'bg-primary-50' : ''
              }`}
            >
              <div className="flex items-center gap-2">
                <Zap className="w-3.5 h-3.5 text-amber-500" />
                <span className="text-sm font-medium text-slate-800">{evt.name}</span>
              </div>
              <p className="text-[11px] text-slate-400 mt-0.5 truncate">{evt.ceType}</p>
            </button>
          ))}
        </div>
      </div>

      {/* Right panel */}
      <div className="flex-1 overflow-y-auto space-y-4">
        <Card>
          <div className="flex items-start justify-between">
            <div>
              <div className="flex items-center gap-3 mb-2">
                <Zap className="w-5 h-5 text-amber-500" />
                <h2 className="text-lg font-bold text-slate-800">{selectedEvent.name}</h2>
                <Badge tone="info">{selectedEvent.status}</Badge>
              </div>
              <p className="text-xs font-mono text-slate-500">{selectedEvent.ceType}</p>
              <p className="text-sm text-slate-600 mt-2">{selectedEvent.description}</p>
            </div>
          </div>
        </Card>

        <Card
          title={t('devportal.exampleTitle')}
          className="relative"
        >
          <button
            onClick={copyExample}
            className="absolute top-4 right-4 text-xs text-slate-400 hover:text-slate-600 flex items-center gap-1"
          >
            {copied ? <Check className="w-3.5 h-3.5" /> : <Copy className="w-3.5 h-3.5" />}
            {copied ? t('common.copied') : t('common.copy')}
          </button>
          <pre className="text-xs font-mono bg-slate-900 text-slate-300 p-4 rounded-lg overflow-x-auto">
            {selectedEvent.example}
          </pre>
        </Card>
      </div>
    </div>
  )
}
