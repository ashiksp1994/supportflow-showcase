import { cn } from '@/lib/utils'

/**
 * The frosted "AI" orb: pure CSS, no images. Layers, back to front:
 * a soft shadow, the milky body (radial gradients), an iridescent rim (blurred conic gradient) and a highlight.
 * It morphs slowly (animate-blob) unless the OS asks for reduced motion.
 */
export function GlassOrb({ size, className }: { size: number; className?: string }) {
  return (
    <div aria-hidden className={cn('pointer-events-none absolute', className)} style={{ width: size, height: size }}>
      <div className="absolute inset-[12%] top-[70%] rounded-full bg-[oklch(0.4_0.02_260/0.25)] blur-3xl" />
      <div className="absolute inset-0 motion-safe:animate-blob"
           style={{
             borderRadius: '50%',
             background: `radial-gradient(circle at 35% 30%, #fff 0%, #f6f7f9 30%, #dfe2e7 62%, #c9cdd4 100%)`,
             boxShadow: 'inset -20px -30px 60px rgba(120,130,150,.25), inset 20px 20px 50px rgba(255,255,255,.9)',
           }}>
        <div className="absolute inset-[6%] rounded-[inherit] opacity-60 blur-xl"
             style={{ background: 'conic-gradient(from 200deg, transparent, #c7c3ff 15%, transparent 30%, #bfe3ff 55%, transparent 70%, #ffd9ef 85%, transparent)' }} />
        <div className="absolute left-[22%] top-[14%] h-[22%] w-[34%] rounded-full bg-white/90 blur-2xl" />
      </div>
    </div>
  )
}
