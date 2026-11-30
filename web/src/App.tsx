import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { useState } from 'react'
import '@/api/client'
import { SimulationsPage } from '@/features/simulations/SimulationsPage'

/** The whole web interface: what is shared by every screen, around the screen itself. */
export default function App() {
  // One per mounted application, so that tests do not share what was fetched.
  const [queryClient] = useState(
    () => new QueryClient({ defaultOptions: { queries: { retry: 1, staleTime: 5_000 } } }),
  )
  return (
    <QueryClientProvider client={queryClient}>
      <div className="min-h-svh bg-background text-foreground">
        <header className="border-b">
          <div className="mx-auto flex max-w-6xl items-center gap-2 px-6 py-4">
            <span aria-hidden className="size-2.5 rounded-full bg-primary" />
            <span className="font-semibold tracking-tight">Spark Collider</span>
          </div>
        </header>
        <main className="mx-auto max-w-6xl px-6 py-8">
          <SimulationsPage />
        </main>
      </div>
    </QueryClientProvider>
  )
}
