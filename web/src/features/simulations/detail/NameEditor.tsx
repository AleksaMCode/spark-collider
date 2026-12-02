import { useMutation, useQueryClient } from '@tanstack/react-query'
import { Pencil } from 'lucide-react'
import { type FormEvent, useState } from 'react'
import { describeFailure } from '@/api/errors'
import {
  getApiSimulationsByIdQueryKey,
  putApiSimulationsByIdNameMutation,
} from '@/api/generated/@tanstack/react-query.gen'
import type { SimulationView } from '@/api/generated/types.gen'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { nameOf, nameToSend, problemWithName } from '../naming'

/**
 * What to show of a simulation once the server answered that it was renamed.
 *
 * If what is shown is newer than the answer, it stays as it is: it was told by the stream after
 * the rename, so it carries the name the simulation has now, which someone else may have changed
 * again. Otherwise only the name is taken from the answer. Nothing else changes with a rename,
 * and how far the simulation is must never go back.
 */
function afterRename(shown: SimulationView | undefined, renamed: SimulationView): SimulationView {
  if (!shown) {
    return renamed
  }
  if (Date.parse(shown.updatedAt) > Date.parse(renamed.updatedAt)) {
    return shown
  }
  return { ...shown, name: renamed.name, updatedAt: renamed.updatedAt }
}

/**
 * Gives a simulation a name, another name, or none. Shown as a small button next to the name,
 * which opens a field to type the name into. Saving an empty field takes the name away.
 */
export function NameEditor({ simulation }: { simulation: SimulationView }) {
  const queryClient = useQueryClient()
  const current = nameOf(simulation)
  // What is being typed; nothing while the field is closed.
  const [typed, setTyped] = useState<string>()
  const [failure, setFailure] = useState<string>()

  const rename = useMutation({
    ...putApiSimulationsByIdNameMutation(),
    onMutate: () => setFailure(undefined),
    onSuccess: (renamed) => {
      // The answer is the simulation as it was when it was renamed. The stream may have told of
      // it since, and what it told must not be put back.
      queryClient.setQueryData<SimulationView>(
        getApiSimulationsByIdQueryKey({ path: { id: simulation.id } }),
        (shown) => afterRename(shown, renamed),
      )
      setTyped(undefined)
    },
    onError: (answer) => {
      // The types promise the server's own description of what is wrong. A request that never
      // reached the server fails with something else.
      const failure: unknown = answer
      setFailure(describeFailure(failure))
    },
  })

  if (typed === undefined) {
    return (
      <Button
        variant="ghost"
        size="sm"
        onClick={() => {
          setFailure(undefined)
          setTyped(current ?? '')
        }}
      >
        <Pencil />
        {current ? 'Rename' : 'Give it a name'}
      </Button>
    )
  }

  const problem = problemWithName(typed) ?? failure
  const save = (event: FormEvent) => {
    event.preventDefault()
    // Not while one is being saved: Enter in the field asks for it as the button does.
    if (!rename.isPending && !problemWithName(typed)) {
      rename.mutate({ path: { id: simulation.id }, body: { name: nameToSend(typed) } })
    }
  }

  return (
    <form onSubmit={save} className="flex flex-col gap-1">
      <div className="flex flex-wrap items-center gap-2">
        <Input
          className="w-72"
          aria-label="Name of the simulation"
          aria-invalid={problem ? true : undefined}
          aria-describedby="simulation-name-note"
          // Not capped here: the spaces around a name do not count, so a cap would cut off the
          // end of a name that is not too long. How long it may be is checked, and said.
          autoComplete="off"
          autoFocus
          // While it is being saved, what was typed is what was sent, and stays so: the answer
          // closes this field, and must not take along something typed since. Read-only rather
          // than disabled, so that the field keeps the focus.
          readOnly={rename.isPending}
          value={typed}
          onChange={(event) => setTyped(event.target.value)}
        />
        <Button
          type="submit"
          size="sm"
          disabled={rename.isPending || Boolean(problemWithName(typed))}
        >
          Save
        </Button>
        <Button
          type="button"
          variant="ghost"
          size="sm"
          // Given up while it is being saved, the field could be opened again for another name,
          // which the answer to this one would then close and throw away.
          disabled={rename.isPending}
          onClick={() => setTyped(undefined)}
        >
          Cancel
        </Button>
      </div>
      <p
        id="simulation-name-note"
        role={problem ? 'alert' : undefined}
        className={`text-xs ${problem ? 'text-destructive' : 'text-muted-foreground'}`}
      >
        {problem ?? 'Leave it empty for a simulation without a name.'}
      </p>
    </form>
  )
}
