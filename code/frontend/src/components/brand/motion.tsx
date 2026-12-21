import { motion, type Variants } from 'motion/react'

/** Parent/child "variants": the parent switches hidden → show, and each child follows with a small delay. */
export const stagger: Variants = { hidden: {}, show: { transition: { staggerChildren: 0.09, delayChildren: 0.1 } } }
export const rise: Variants = {
  hidden: { opacity: 0, y: 24, filter: 'blur(6px)' },
  show: { opacity: 1, y: 0, filter: 'blur(0px)', transition: { duration: 0.6, ease: [0.22, 1, 0.36, 1] } },
}

/**
 * Words that "ink in" one after another, from faint grey to full black — the headline effect from the reference.
 * `from` = the word index where the black part starts; earlier words stay a soft grey gradient.
 */
export function WordReveal({ text, from = 0, className }: { text: string; from?: number; className?: string }) {
  const words = text.split(' ')
  return (
    <motion.span className={className} initial="hidden" animate="show"
                 variants={{ hidden: {}, show: { transition: { staggerChildren: 0.12, delayChildren: 0.35 } } }}>
      {words.map((word, i) => (
        <motion.span key={i} className="inline-block whitespace-pre"
                     variants={{
                       hidden: { opacity: 0, y: 12, filter: 'blur(8px)' },
                       show: { opacity: 1, y: 0, filter: 'blur(0px)', transition: { duration: 0.7, ease: [0.22, 1, 0.36, 1] } },
                     }}>
          <span className={i < from ? 'bg-gradient-to-r from-foreground/15 to-foreground/45 bg-clip-text text-transparent' : undefined}>
            {word}
          </span>
          {i < words.length - 1 ? ' ' : ''}
        </motion.span>
      ))}
    </motion.span>
  )
}
