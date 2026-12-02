import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { lazy, Suspense, useState } from 'react'
import { BrowserRouter, Link, Route, Routes } from 'react-router'
import '@/api/client'
import { Skeleton } from '@/components/ui/skeleton'
import { Toaster } from '@/components/ui/sonner'
import { EndNotices } from '@/features/simulations/notices/EndNotices'
import { SimulationsPage } from '@/features/simulations/SimulationsPage'

// The other screens are fetched when they are first opened. The view of a simulation brings
// the chart library with it, which is larger than everything else together.
const SimulationPage = lazy(() =>
  import('@/features/simulations/detail/SimulationPage').then((module) => ({
    default: module.SimulationPage,
  })),
)
const ComparePage = lazy(() =>
  import('@/features/simulations/compare/ComparePage').then((module) => ({
    default: module.ComparePage,
  })),
)
const NewSimulationPage = lazy(() =>
  import('@/features/simulations/form/NewSimulationPage').then((module) => ({
    default: module.NewSimulationPage,
  })),
)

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
        {/* In front of the screens, so that its stream is opened before any of theirs. */}
        <EndNotices />
        {/* At the top, in the middle: over the empty part of the header, and over none of the
            buttons at the corners of the screens. */}
        <Toaster position="top-center" />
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
            <Suspense fallback={<Skeleton className="h-9 w-64" />}>
              <Routes>
                <Route path="/" element={<SimulationsPage />} />
                <Route path="/simulations/new" element={<NewSimulationPage />} />
                <Route path="/compare" element={<ComparePage />} />
                <Route path="/simulations/:id" element={<SimulationPage />} />
                <Route path="*" element={<NotFound />} />
              </Routes>
            </Suspense>
          </main>
        </div>
      </BrowserRouter>
    </QueryClientProvider>
  )
}
