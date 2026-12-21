import { motion, useReducedMotion, useTime, useTransform, type MotionValue } from 'motion/react'
import { Mail, MessagesSquare, ShieldCheck, Sparkles, Ticket, type LucideIcon } from 'lucide-react'
import { cn } from '@/lib/utils'

const BADGES: { icon: LucideIcon; label: string }[] = [
  { icon: Mail, label: 'Email' },
  { icon: Sparkles, label: 'AI drafts' },
  { icon: Ticket, label: 'Tickets' },
  { icon: ShieldCheck, label: 'Approvals' },
  { icon: MessagesSquare, label: 'Chat' },
]

/**
 * A thick ring with channel badges travelling around it, each leaving a blurred trail.
 * Decorative only (aria-hidden). With "reduce motion" switched on in the OS, everything stands still.
 */
export function Orbit({ size, thickness, degreesPerSecond = 7, className }: {
  size: number
  thickness: number
  degreesPerSecond?: number
  className?: string
}) {
  const reduce = useReducedMotion()
  // useTime() is a MotionValue that ticks every frame. useTransform derives a new value from it.
  // MotionValues update the DOM directly, so the spinning ring never re-renders React components.
  const time = useTime()
  const spin = useTransform(time, (ms) => (reduce ? 0 : ((ms / 1000) * degreesPerSecond) % 360))
  const radius = size / 2 - thickness / 2

  return (
    <div aria-hidden className={cn('pointer-events-none absolute', className)} style={{ width: size, height: size }}>
      <div className="absolute inset-0 rounded-full border-[oklch(0.17_0.005_260/0.07)] [mask-image:linear-gradient(200deg,black_45%,transparent_90%)]"
           style={{ borderWidth: thickness }} />
      <motion.div className="absolute inset-0" style={{ rotate: spin }}>
        {BADGES.map((badge, i) => (
          <Badge key={badge.label} icon={badge.icon} angle={(360 / BADGES.length) * i} radius={radius} spin={spin} />
        ))}
      </motion.div>
    </div>
  )
}

function Badge({ icon: Icon, angle, radius, spin }: { icon: LucideIcon; angle: number; radius: number; spin: MotionValue<number> }) {
  // The ring turns clockwise; turn the icon the other way by the same amount so it stays upright.
  const upright = useTransform(spin, (s) => -(s + angle))
  return (
    // Place the badge on the ring: rotate to its angle, then push it out by the radius.
    // In this rotated frame the badge travels towards +y, so its trail sits above it (−y).
    <div className="absolute left-1/2 top-1/2" style={{ transform: `rotate(${angle}deg) translateX(${radius}px)` }}>
      <div className="absolute bottom-0 left-0 h-40 w-12 -translate-x-1/2 rounded-full bg-gradient-to-t from-foreground/25 via-foreground/5 via-30% to-transparent blur-md" />
      <motion.div style={{ rotate: upright, x: '-50%', y: '-50%' }}
                  className="absolute left-0 top-0 grid size-14 place-items-center rounded-full bg-card/80 text-foreground shadow-xl ring-1 ring-border backdrop-blur">
        <Icon className="size-5" strokeWidth={1.75} />
      </motion.div>
    </div>
  )
}
