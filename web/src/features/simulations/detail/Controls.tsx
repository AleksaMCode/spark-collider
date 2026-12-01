import { useMutation, useQueryClient } from '@tanstack/react-query'
import { type FormEvent, useEffect, useState } from 'react'
import { useNavigate } from 'react-router'
import { describeFailure } from '@/api/errors'
import {
  deleteApiSimulationsByIdMutation,
  getApiSimulationsByIdQueryKey,
  postApiSimulationsByIdResumeMutation,
  postApiSimulationsByIdStopMutation,
} from '@/api/generated/@tanstack/react-query.gen'
import type { SimulationView } from '@/api/generated/types.gen'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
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
import { Input } from '@/components/ui/input'

/** Whether a simulation is waiting or running, which is when it can be stopped and nothing else. */
function isActive(simulation: SimulationView): boolean {
  return simulation.status === 'QUEUED' || simulation.status === 'RUNNING'
}

/**
 * The run a simulation would go on to if it is continued without saying otherwise. One that
 * finished has nothing left to do, so it is offered as many runs again as it was created with.
 */
function nextTarget(simulation: SimulationView): number {
  return simulation.status === 'FINISHED'
    ? simulation.targetRuns + simulation.spec.runs
    : simulation.targetRuns
}

/** What can be done to a simulation in the state it is in: stop it, continue it, remove it. */
export function Controls({ simulation }: { simulation: SimulationView }) {
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const [failure, setFailure] = useState<string>()
  // What was typed as the run to stop at, with the state it was typed in.
  const [target, setTarget] = useState<{ typed: string; in: string }>()
  const path = { id: simulation.id }

  const answered = {
    onMutate: () => setFailure(undefined),
    onSuccess: (changed: SimulationView) =>
      queryClient.setQueryData(getApiSimulationsByIdQueryKey({ path }), changed),
    onError: (error: unknown) => setFailure(describeFailure(error)),
  }
  const stop = useMutation({ ...postApiSimulationsByIdStopMutation(), ...answered })
  const resume = useMutation({ ...postApiSimulationsByIdResumeMutation(), ...answered })
  const remove = useMutation({
    ...deleteApiSimulationsByIdMutation(),
    onMutate: answered.onMutate,
    onSuccess: () => navigate('/'),
    onError: answered.onError,
  })

  // What was typed is kept only for the state it was typed in. Once the simulation was continued
  // from somewhere else, ran, or has another target, the run it would go on to is offered again:
  // what was typed may no longer even be above the runs it has completed.
  const state = `${simulation.status} ${simulation.targetRuns}`
  const typedTarget = target?.in === state ? target.typed : String(nextTarget(simulation))
  const targetRuns = Number(typedTarget)
  const targetIsValid = Number.isSafeInteger(targetRuns) && targetRuns > 0

  const continueIt = (event: FormEvent) => {
    event.preventDefault()
    setTarget(undefined)
    resume.mutate({ path, body: { targetRuns } })
  }

  // A running simulation finishes its run before it stops, which can take a while. Once it has
  // stopped, the request to stop it is over and done with: if the simulation runs again later,
  // it is not being stopped.
  const stopping = stop.isSuccess && simulation.status === 'RUNNING'
  const { reset: forgetStop } = stop
  useEffect(() => {
    if (simulation.status !== 'RUNNING') {
      forgetStop()
    }
  }, [simulation.status, forgetStop])

  return (
    <div className="flex flex-col gap-3">
      {failure && (
        <Alert variant="destructive">
          <AlertTitle>That could not be done</AlertTitle>
          <AlertDescription>{failure}</AlertDescription>
        </Alert>
      )}

      {isActive(simulation) ? (
        <div className="flex items-center gap-3">
          <Button
            variant="outline"
            disabled={stop.isPending || stopping}
            onClick={() => stop.mutate({ path })}
          >
            Stop
          </Button>
          {stopping && (
            <span className="text-sm text-muted-foreground" role="status">
              Stopping after the run that is under way.
            </span>
          )}
        </div>
      ) : (
        <div className="flex flex-wrap items-end gap-3">
          <form onSubmit={continueIt} className="flex items-end gap-2">
            <label className="flex flex-col gap-1 text-sm">
              <span className="text-muted-foreground">Run until run</span>
              <Input
                className="w-28"
                type="text"
                inputMode="numeric"
                autoComplete="off"
                value={typedTarget}
                aria-invalid={targetIsValid ? undefined : true}
                onChange={(event) => setTarget({ typed: event.target.value, in: state })}
              />
            </label>
            <Button type="submit" disabled={!targetIsValid || resume.isPending}>
              Continue
            </Button>
          </form>

          <AlertDialog>
            <AlertDialogTrigger asChild>
              <Button variant="destructive" disabled={remove.isPending}>
                Remove
              </Button>
            </AlertDialogTrigger>
            <AlertDialogContent>
              <AlertDialogHeader>
                <AlertDialogTitle>Remove this simulation?</AlertDialogTitle>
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
        </div>
      )}
    </div>
  )
}
