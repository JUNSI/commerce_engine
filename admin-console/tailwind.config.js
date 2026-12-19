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
          page: '#F5F6F8',
          border: '#E2E6EB',
          ink: '#182330',
          muted: '#566574',
        },
        status: {
          success: '#167653',
          warning: '#98600A',
          error: '#B93838',
          info: '#285FA5',
        },
      },
      fontFamily: {
        sans: ["Inter", "PingFang SC", "Microsoft YaHei", "-apple-system", "BlinkMacSystemFont", "Segoe UI", "sans-serif"],
        mono: ["JetBrains Mono", "SFMono-Regular", "Consolas", "monospace"],
      },
      animation: {
        'pulse-slow': 'pulse 3s cubic-bezier(0.4, 0, 0.6, 1) infinite',
      },
    },
  },
  plugins: [],
}
