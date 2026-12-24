import { Analytics } from '@vercel/analytics/next'
import type { Metadata, Viewport } from 'next'
import { DM_Sans, Instrument_Serif } from 'next/font/google'
import { AppPreloader } from '@/components/app/AppPreloader'
import './globals.css'

const dmSans = DM_Sans({ subsets: ['latin'], variable: '--font-sans' })
const instrumentSerif = Instrument_Serif({ subsets: ['latin'], variable: '--font-serif', weight: '400' })

export const metadata: Metadata = {
  title: 'Memento',
  description: 'Private offline trip memories for friends and family.',
}

export const viewport: Viewport = {
  themeColor: '#f5f3f8',
  viewportFit: 'cover',
  userScalable: false,
}

const THEME_INIT_SCRIPT = `(function(){try{var s=localStorage.getItem('memento-theme');var t=s==='dark'?'dark':'light';var c=t==='dark'?'#101010':'#f5f3f8';var r=document.documentElement;r.dataset.theme=t;r.style.colorScheme=t;var m=document.querySelector('meta[name="theme-color"]');if(!m){m=document.createElement('meta');m.name='theme-color';document.head.appendChild(m);}m.setAttribute('content',c);var cs=document.querySelector('meta[name="color-scheme"]');if(!cs){cs=document.createElement('meta');cs.name='color-scheme';document.head.appendChild(cs);}cs.setAttribute('content',t);}catch(e){}})();`

export default function RootLayout({ children }: Readonly<{ children: React.ReactNode }>) {
  return (
    <html lang="en" data-theme="light" suppressHydrationWarning>
      <head>
        <meta name="color-scheme" content="light" />
        <script dangerouslySetInnerHTML={{ __html: THEME_INIT_SCRIPT }} />
      </head>
      <body className={`${dmSans.variable} ${instrumentSerif.variable} antialiased`}>
        <AppPreloader />
        {children}
        {process.env.NODE_ENV === 'production' && <Analytics />}
      </body>
    </html>
  )
}

