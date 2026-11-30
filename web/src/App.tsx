import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { useState } from 'react'
import { BrowserRouter, Link, Route, Routes } from 'react-router'
import '@/api/client'
import { NewSimulationPage } from '@/features/simulations/form/NewSimulationPage'
import { SimulationsPage } from '@/features/simulations/SimulationsPage'

/** What is shown at an address none of the screens has. */
function NotFound() {
  return (
    <section className="flex flex-col items-start gap-2">
      <h1 className="text-xl font-semibold">There is nothing at this address</h1>
      <Link to="/" className="text-sm underline underline-offset-4">
        Go to the simulations
      </Link>
    </section>
  )
}

/** The whole web interface: what is shared by every screen, around the screen itself. */
export default function App() {
  // One per mounted application, so that tests do not share what was fetched.
  const [queryClient] = useState(
    () => new QueryClient({ defaultOptions: { queries: { retry: 1, staleTime: 5_000 } } }),
  )
  return (
    <QueryClientProvider client={queryClient}>
      <BrowserRouter>
        <div className="min-h-svh bg-background text-foreground">
          <header className="border-b">
            <div className="mx-auto flex max-w-6xl items-center px-6 py-4">
              <Link to="/" className="flex items-center gap-2 font-semibold tracking-tight">
                <span aria-hidden className="size-2.5 rounded-full bg-primary" />
                Spark Collider
              </Link>
            </div>
          </header>
          <main className="mx-auto max-w-6xl px-6 py-8">
            <Routes>
              <Route path="/" element={<SimulationsPage />} />
              <Route path="/simulations/new" element={<NewSimulationPage />} />
              <Route path="*" element={<NotFound />} />
            </Routes>
          </main>
        </div>
      </BrowserRouter>
    </QueryClientProvider>
  )
}
