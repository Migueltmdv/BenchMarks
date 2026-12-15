// Tema de Tailwind del cliente web de BenchMarks.
// Los colores apuntan a las variables CSS de site.css, así el tema oscuro cambia solo con ellas.
// tailwind.css se genera y se versiona (no hay paso de build en Gradle). Para regenerarlo: npx tailwindcss@3.4.17 --config tailwind.config.js --content './src/main/resources/static/**/*.{html,js}' --output src/main/resources/static/tailwind.css
/** @type {import('tailwindcss').Config} */
module.exports = {
  content: ['./src/main/resources/static/**/*.{html,js}'],
  darkMode: 'class',
  theme: {
    extend: {
      colors: {
        bg: 'var(--bg)',
        surface: 'var(--surface)',
        'surface-2': 'var(--surface-2)',
        line: 'var(--line)',
        ink: 'var(--ink)',
        muted: 'var(--muted)',
        park: 'var(--park)',
        'park-soft': 'var(--park-soft)',
        lichen: 'var(--lichen)',
        'lichen-ink': 'var(--lichen-ink)',
        danger: 'var(--danger)'
      },
      fontFamily: {
        display: ['"Big Shoulders Display"', '"Arial Narrow"', 'sans-serif'],
        sans: ['Overpass', 'system-ui', 'sans-serif']
      }
    }
  }
};
