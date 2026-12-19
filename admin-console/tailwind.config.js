/** @type {import('tailwindcss').Config} */
export default {
  darkMode: 'class',
  content: [
    "./index.html",
    "./src/**/*.{js,ts,jsx,tsx}",
  ],
  theme: {
    extend: {
      colors: {
        primary: {
          50: '#EEF3F7',
          100: '#DDE7EF',
          200: '#C2D3E0',
          300: '#9BB5CA',
          400: '#6C8BA6',
          500: '#234560',
          600: '#19364D',
          700: '#142536',
          800: '#0F1D2B',
          900: '#0A1420',
        },
        commerce: {
          core: '#142536',
          api: '#234560',
          event: '#B29868',
          oms: '#167653',
          infra: '#285FA5',
        },
        surface: {
          page: 'rgb(var(--surface-page) / <alpha-value>)',
          card: 'rgb(var(--surface-card) / <alpha-value>)',
          elevated: 'rgb(var(--surface-elevated) / <alpha-value>)',
          subtle: 'rgb(var(--surface-subtle) / <alpha-value>)',
          border: 'rgb(var(--surface-border) / <alpha-value>)',
          strong: 'rgb(var(--surface-border-strong) / <alpha-value>)',
          ink: 'rgb(var(--surface-ink) / <alpha-value>)',
          secondary: 'rgb(var(--surface-secondary) / <alpha-value>)',
          muted: 'rgb(var(--surface-muted) / <alpha-value>)',
          disabled: 'rgb(var(--surface-disabled) / <alpha-value>)',
        },
        status: {
          success: 'rgb(var(--status-success) / <alpha-value>)',
          warning: 'rgb(var(--status-warning) / <alpha-value>)',
          error: 'rgb(var(--status-error) / <alpha-value>)',
          info: 'rgb(var(--status-info) / <alpha-value>)',
          'success-bg': 'rgb(var(--status-success-bg) / <alpha-value>)',
          'warning-bg': 'rgb(var(--status-warning-bg) / <alpha-value>)',
          'error-bg': 'rgb(var(--status-error-bg) / <alpha-value>)',
          'info-bg': 'rgb(var(--status-info-bg) / <alpha-value>)',
          'success-border': 'rgb(var(--status-success-border) / <alpha-value>)',
          'warning-border': 'rgb(var(--status-warning-border) / <alpha-value>)',
          'error-border': 'rgb(var(--status-error-border) / <alpha-value>)',
          'info-border': 'rgb(var(--status-info-border) / <alpha-value>)',
        },
      },
      fontFamily: {
        sans: ["Inter", "PingFang SC", "Microsoft YaHei", "-apple-system", "BlinkMacSystemFont", "Segoe UI", "sans-serif"],
        mono: ["JetBrains Mono", "SFMono-Regular", "Consolas", "monospace"],
      },
      borderRadius: {
        sm: '6px',
        md: '8px',
        lg: '12px',
        xl: '16px',
      },
      boxShadow: {
        xs: '0 1px 2px rgba(15, 29, 43, 0.04)',
        sm: '0 1px 3px rgba(15, 29, 43, 0.08)',
        md: '0 4px 12px rgba(15, 29, 43, 0.10)',
        lg: '0 16px 40px rgba(15, 29, 43, 0.18)',
      },
      animation: {
        'pulse-slow': 'pulse 3s cubic-bezier(0.4, 0, 0.6, 1) infinite',
      },
    },
  },
  plugins: [],
}
