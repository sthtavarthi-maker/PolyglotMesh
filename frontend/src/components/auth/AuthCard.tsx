import type { ReactNode } from 'react'
import { Container } from '../layout/Container'

type AuthCardProps = {
  title: string
  description: string
  children: ReactNode
  footer: ReactNode
}

/**
 * Centred panel shared by the sign-in and registration pages. It follows the
 * landing page surfaces (surface card, line border, brand accent button).
 */
export function AuthCard({ title, description, children, footer }: AuthCardProps) {
  return (
    <Container className="py-12 sm:py-16">
      <div className="border-line bg-surface rounded-panel mx-auto w-full max-w-md border p-6 sm:p-8">
        <div className="mb-6">
          <h1 className="text-2xl font-semibold tracking-tight">{title}</h1>
          <p className="text-muted mt-2 text-sm leading-relaxed">{description}</p>
        </div>

        {children}

        <div className="border-line text-muted mt-6 border-t pt-5 text-sm">
          {footer}
        </div>
      </div>
    </Container>
  )
}
