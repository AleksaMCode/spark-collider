import { useMutation } from '@tanstack/react-query'
import { Copy, LoaderCircle, Play, Square, Trash2 } from 'lucide-react'
import { useEffect } from 'react'
import { Link } from 'react-router'
import { describeFailure } from '@/api/errors'
import {
  deleteApiSimulationsByIdMutation,
  postApiSimulationsByIdResumeMutation,
  postApiSimulationsByIdStopMutation,
} from '@/api/generated/@tanstack/react-query.gen'
import type { SimulationView } from '@/api/generated/types.gen'
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
  AlertDialogTrigger,
} from '@/components/ui/alert-dialog'
import { Button } from '@/components/ui/button'
import { copyOf } from './form/copy'
import { actionsFor } from './status'

type RowActionsProps = {
  simulation: SimulationView
  /** Called when something is asked for, with nothing, and when it failed, with why. */
  onFailure: (why: string | undefined) => void
  /** Called once something was done, so that the list can be fetched again. */
  onDone: () => void
  /** Called once the simulation was removed, with its id. */
  onRemoved: (id: string) => void
}

/**
 * What can be done to a simulation without opening it: stop it while it waits or runs, go on with
 * it where it was stopped, was interrupted or failed, and remove it otherwise. Each is an icon
 * with its meaning as a name and a tooltip.
 */
export function RowActions({ simulation, onFailure, onDone, onRemoved }: RowActionsProps) {
  const name = simulation.id.slice(0, 8)
  const path = { id: simulation.id }
  const can = actionsFor(simulation.status)

  const answered = {
    onMutate: () => onFailure(undefined),
    onSuccess: onDone,
    onError: (error: unknown) => onFailure(`Simulation ${name}: ${describeFailure(error)}`),
  }
  const stop = useMutation({ ...postApiSimulationsByIdStopMutation(), ...answered })
  const resume = useMutation({ ...postApiSimulationsByIdResumeMutation(), ...answered })
  const remove = useMutation({
    ...deleteApiSimulationsByIdMutation(),
    ...answered,
    // The server's answer is enough to know that it is gone. The stream tells of it too, but
    // may not be connected just then.
    onSuccess: () => {
      onRemoved(simulation.id)
      onDone()
    },
  })

  // A running simulation finishes its run before it stops, which can take a while. Once it has
  // stopped, the request to stop it is over and done with: if it runs again later, it is not
  // being stopped.
  const stopping = stop.isSuccess && simulation.status === 'RUNNING'
  const { reset: forgetStop } = stop
  useEffect(() => {
    if (simulation.status !== 'RUNNING') {
      forgetStop()
    }
  }, [simulation.status, forgetStop])

  return (
    <div className="flex items-center justify-end gap-1">
      {/* Always there, and first, so that it is in the same place in every row. */}
      <Button variant="ghost" size="icon-sm" asChild>
        <Link
          to={copyOf(simulation.id)}
          aria-label={`New simulation with the settings of ${name}`}
          title="New simulation with these settings"
        >
          <Copy />
        </Link>
      </Button>
      {can.stop &&
        (stopping ? (
          <Button
            variant="ghost"
            size="icon-sm"
            disabled
            aria-label={`Simulation ${name} is stopping after the run that is under way`}
            title="Stopping after the run that is under way"
          >
            <LoaderCircle className="animate-spin" />
          </Button>
        ) : (
          <Button
            variant="ghost"
            size="icon-sm"
            disabled={stop.isPending}
            aria-label={`Stop simulation ${name}`}
            title="Stop"
            onClick={() => stop.mutate({ path })}
          >
            <Square />
          </Button>
        ))}

      {can.resume && (
        <Button
          variant="ghost"
          size="icon-sm"
          disabled={resume.isPending}
          aria-label={`Continue simulation ${name}`}
          title={`Continue to run ${simulation.targetRuns}`}
          // An empty request keeps the run the simulation was going to.
          onClick={() => resume.mutate({ path, body: {} })}
        >
          <Play />
        </Button>
      )}

      {can.remove &&
        (remove.isPending ? (
          // Removing takes a moment: the saved beam goes first.
          <Button
            variant="ghost"
            size="icon-sm"
            disabled
            aria-label={`Simulation ${name} is being removed`}
            title="Being removed"
          >
            <LoaderCircle className="animate-spin" />
          </Button>
        ) : (
          <AlertDialog>
            <AlertDialogTrigger asChild>
              <Button
                variant="ghost"
                size="icon-sm"
                aria-label={`Remove simulation ${name}`}
                title="Remove"
              >
                <Trash2 />
              </Button>
            </AlertDialogTrigger>
            <AlertDialogContent>
              <AlertDialogHeader>
                <AlertDialogTitle>Remove simulation {name}?</AlertDialogTitle>
                <AlertDialogDescription>
                  Its runs and its saved beam are removed with it. This cannot be undone.
                </AlertDialogDescription>
              </AlertDialogHeader>
              <AlertDialogFooter>
                <AlertDialogCancel>Keep it</AlertDialogCancel>
                <AlertDialogAction variant="destructive" onClick={() => remove.mutate({ path })}>
                  Remove simulation
                </AlertDialogAction>
              </AlertDialogFooter>
            </AlertDialogContent>
          </AlertDialog>
        ))}
    </div>
  )
}
