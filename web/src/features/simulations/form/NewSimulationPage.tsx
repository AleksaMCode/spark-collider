import { useMutation, useQuery } from '@tanstack/react-query'
import { type FormEvent, useRef, useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { describeFailure, isApiError } from '@/api/errors'
import {
  getApiSimulationsByIdOptions,
  postApiSimulationsMutation,
} from '@/api/generated/@tanstack/react-query.gen'
import type { DecayMode, SimulationView, SourceSpec } from '@/api/generated/types.gen'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Button } from '@/components/ui/button'
import {
  Field,
  FieldDescription,
  FieldError,
  FieldGroup,
  FieldLabel,
  FieldLegend,
  FieldSet,
} from '@/components/ui/field'
import { Input } from '@/components/ui/input'
import { NativeSelect, NativeSelectOption } from '@/components/ui/native-select'
import { Skeleton } from '@/components/ui/skeleton'
import { nameToSend, problemWithName } from '../naming'
import { COPY_OF } from './copy'
import { PenaltyCurves } from './PenaltyCurves'
import {
  BEAM,
  DECAYS,
  type FormValues,
  initialValues,
  type NumberField,
  problemsIn,
  RUNS,
  SCALING,
  type Section,
  shownFields,
  SOURCES,
  toSpec,
} from './settings'

/** What the server calls the name of a simulation in a request, and the start of a setting's. */
const NAME = 'name'
const SETTINGS = 'spec.'

type NumberInputProps = {
  field: NumberField
  value: string
  problem: string | undefined
  onChange: (value: string) => void
}

/** One number of the settings: its name, where it is typed, and what it means or what is wrong. */
function NumberInput({ field, value, problem, onChange }: NumberInputProps) {
  const describedBy = `${field.name}-${problem ? 'error' : 'hint'}`
  return (
    <Field data-invalid={problem ? true : undefined}>
      <FieldLabel htmlFor={field.name}>{field.label}</FieldLabel>
      <Input
        id={field.name}
        name={field.name}
        // Text, not a number field: those change the value on scrolling and hide what was typed
        // when it is not a number, so that it could not be said what is wrong with it.
        type="text"
        inputMode={field.whole ? 'numeric' : 'decimal'}
        autoComplete="off"
        value={value}
        aria-invalid={problem ? true : undefined}
        aria-describedby={describedBy}
        onChange={(event) => onChange(event.target.value)}
      />
      {problem ? (
        <FieldError id={describedBy}>{problem}</FieldError>
      ) : (
        <FieldDescription id={describedBy}>{field.hint}</FieldDescription>
      )}
    </Field>
  )
}

type FieldsProps = {
  fields: NumberField[]
  values: FormValues
  problems: Record<string, string>
  onChange: (name: string, value: string) => void
}

function Fields({ fields, values, problems, onChange }: FieldsProps) {
  return (
    <div className="grid gap-x-6 gap-y-5 sm:grid-cols-2 lg:grid-cols-3">
      {fields.map((field) => (
        <NumberInput
          key={field.name}
          field={field}
          value={values.numbers[field.name] ?? ''}
          problem={problems[field.name]}
          onChange={(value) => onChange(field.name, value)}
        />
      ))}
    </div>
  )
}

function SectionOf({ section, children }: { section: Section; children: React.ReactNode }) {
  return (
    <FieldSet>
      <FieldLegend>{section.title}</FieldLegend>
      <FieldDescription>{section.description}</FieldDescription>
      {children}
    </FieldSet>
  )
}

/**
 * The form that creates a simulation. It starts with the settings of the simulation it is given
 * a copy of, or with the defaults.
 */
function SimulationForm({ copied }: { copied?: SimulationView }) {
  const navigate = useNavigate()
  const [values, setValues] = useState(() => initialValues(copied?.spec))
  // What to call the simulation. A copy does not take over the name of what it copies.
  const [name, setName] = useState('')
  const [problems, setProblems] = useState<Record<string, string>>({})
  const [refusal, setRefusal] = useState<string>()
  // The values the last request was made of. They can be changed while it is on its way.
  const sent = useRef<FormValues>(values)
  const sentName = useRef(name)

  const create = useMutation({
    ...postApiSimulationsMutation(),
    onError: (answer) => {
      // The types promise the server's own description of what is wrong. A request that never
      // reached the server fails with something else.
      const failure: unknown = answer
      if (!isApiError(failure)) {
        setRefusal('The server did not answer. Check that it is running.')
        return
      }
      // What the server names is shown at its field. Anything it names that the form does not
      // show, and anything that is about the request as a whole, is said above the form.
      const shown = new Set(shownFields(values).map((field) => field.name))
      const shownWhenSent = new Set(shownFields(sent.current).map((field) => field.name))
      const atFields: Record<string, string> = {}
      const elsewhere: string[] = []
      for (const problem of failure.problems) {
        const { message } = problem
        // The server names a setting by where it is in the request, inside "spec". The form
        // knows it by where it is in the settings.
        const field = problem.field.startsWith(SETTINGS)
          ? problem.field.slice(SETTINGS.length)
          : problem.field
        if (field === NAME) {
          // As for the settings below: a name changed since it was sent is not the one refused.
          if (name === sentName.current) {
            atFields[NAME] = message
          }
          continue
        }
        // A value changed since it was sent is not the one the server refused. It is checked
        // again when the form is sent again.
        if (values.numbers[field] !== sent.current.numbers[field]) {
          continue
        }
        // Nor is one that was sent, but that another kind of first beam or decay chosen since
        // hides: it is not sent again. A value the form never shows is still said above it.
        if (shownWhenSent.has(field) && !shown.has(field)) {
          continue
        }
        if (shown.has(field)) {
          atFields[field] = message
        } else {
          elsewhere.push(`${field} ${message}`)
        }
      }
      setProblems(atFields)
      const nothingAtFields = Object.keys(atFields).length === 0
      setRefusal(
        elsewhere.length > 0 ? elsewhere.join('. ') : nothingAtFields ? failure.message : undefined,
      )
    },
  })

  const change = (name: string, value: string) => {
    setValues((current) => ({ ...current, numbers: { ...current.numbers, [name]: value } }))
    // What was wrong with the field may no longer be; it is checked again when the form is sent.
    setProblems((current) =>
      Object.fromEntries(Object.entries(current).filter(([at]) => at !== name)),
    )
  }

  // Choosing another kind of first beam or decay hides some fields. What was wrong with them is
  // no longer said, since they are not sent; what is wrong with the fields still shown stays.
  const chooseKind = (chosen: FormValues) => {
    setValues(chosen)
    const shown = new Set(shownFields(chosen).map((field) => field.name))
    setProblems((current) =>
      Object.fromEntries(Object.entries(current).filter(([at]) => shown.has(at))),
    )
  }

  const submit = (event: FormEvent) => {
    event.preventDefault()
    setRefusal(undefined)
    const nameProblem = problemWithName(name)
    const found = { ...problemsIn(values), ...(nameProblem ? { [NAME]: nameProblem } : {}) }
    setProblems(found)
    if (Object.keys(found).length === 0) {
      sent.current = values
      sentName.current = name
      // The new simulation is opened only while the form is still there: whoever left it while
      // it was being sent is not taken back. Given here and not to useMutation, which would
      // still do it after the form is gone.
      create.mutate(
        { body: { name: nameToSend(name), spec: toSpec(values) } },
        { onSuccess: (created) => navigate(`/simulations/${created.id}`) },
      )
    }
  }

  const fields = { values, problems, onChange: change }
  const problemCount = Object.keys(problems).length

  return (
    <form onSubmit={submit} noValidate className="flex max-w-4xl flex-col gap-8">
      <div>
        <h1 className="text-xl font-semibold">New simulation</h1>
        <p className="text-sm text-muted-foreground">
          {copied ? (
            <>
              It starts with the settings of simulation{' '}
              <Link
                to={`/simulations/${copied.id}`}
                title={copied.id}
                className="font-mono text-xs underline underline-offset-4"
              >
                {copied.id.slice(0, 8)}
              </Link>
              , but not with its name. With the same random seed and settings it would give the same
              results, so change what is to be tried.
            </>
          ) : (
            'It starts with the settings the simulation uses by itself.'
          )}{' '}
          It waits in the queue until it is its turn to run.
        </p>
      </div>

      {(refusal || problemCount > 0) && (
        <Alert variant="destructive">
          <AlertTitle>The simulation was not created</AlertTitle>
          <AlertDescription>
            {refusal ??
              (problemCount === 1
                ? 'One value has to be changed. It is marked below.'
                : `${problemCount} values have to be changed. They are marked below.`)}
          </AlertDescription>
        </Alert>
      )}

      <FieldGroup className="gap-10">
        <Field data-invalid={problems[NAME] ? true : undefined} className="sm:max-w-md">
          <FieldLabel htmlFor="simulation-name">Name</FieldLabel>
          <Input
            id="simulation-name"
            name={NAME}
            type="text"
            autoComplete="off"
            // Not capped here: the spaces around a name do not count, so a cap would cut off the
            // end of a name that is not too long. How long it may be is checked, and said.
            value={name}
            aria-invalid={problems[NAME] ? true : undefined}
            aria-describedby={`simulation-name-${problems[NAME] ? 'error' : 'hint'}`}
            onChange={(event) => {
              setName(event.target.value)
              setProblems((current) =>
                Object.fromEntries(Object.entries(current).filter(([at]) => at !== NAME)),
              )
            }}
          />
          {problems[NAME] ? (
            <FieldError id="simulation-name-error">{problems[NAME]}</FieldError>
          ) : (
            <FieldDescription id="simulation-name-hint">
              What to call the simulation. It can be left empty, and changed later.
            </FieldDescription>
          )}
        </Field>

        <SectionOf section={BEAM}>
          <Fields fields={BEAM.fields} {...fields} />
        </SectionOf>

        <SectionOf section={RUNS}>
          <Fields fields={RUNS.fields} {...fields} />
        </SectionOf>

        <FieldSet>
          <FieldLegend>First beam</FieldLegend>
          <FieldDescription>The energy and the charge the particles start with.</FieldDescription>
          <Field className="sm:max-w-xs">
            <FieldLabel htmlFor="source.type">Energy and charge</FieldLabel>
            <NativeSelect
              id="source.type"
              value={values.source}
              onChange={(event) =>
                chooseKind({ ...values, source: event.target.value as SourceSpec['type'] })
              }
            >
              {Object.entries(SOURCES).map(([kind, { label }]) => (
                <NativeSelectOption key={kind} value={kind}>
                  {label}
                </NativeSelectOption>
              ))}
            </NativeSelect>
          </Field>
          <Fields fields={SOURCES[values.source].fields} {...fields} />
        </FieldSet>

        <FieldSet>
          <FieldLegend>Decay</FieldLegend>
          <FieldDescription>How the selected seeds become the next beam.</FieldDescription>
          <Field className="sm:max-w-xs">
            <FieldLabel htmlFor="decay.type">Mode</FieldLabel>
            <NativeSelect
              id="decay.type"
              value={values.decay}
              aria-describedby="decay.type-hint"
              onChange={(event) =>
                chooseKind({ ...values, decay: event.target.value as DecayMode })
              }
            >
              {Object.entries(DECAYS).map(([mode, { label }]) => (
                <NativeSelectOption key={mode} value={mode}>
                  {label}
                </NativeSelectOption>
              ))}
            </NativeSelect>
            <FieldDescription id="decay.type-hint">{DECAYS[values.decay].hint}</FieldDescription>
          </Field>
          <Fields fields={DECAYS[values.decay].fields} {...fields} />
        </FieldSet>

        <SectionOf section={SCALING}>
          <Fields fields={SCALING.fields} {...fields} />
          <PenaltyCurves numbers={values.numbers} />
        </SectionOf>
      </FieldGroup>

      <div className="flex items-center gap-3">
        <Button type="submit" disabled={create.isPending}>
          {create.isPending ? 'Creating…' : 'Create simulation'}
        </Button>
        <Button variant="ghost" asChild>
          <Link to="/">Cancel</Link>
        </Button>
      </div>
    </form>
  )
}

/**
 * The screen on which a simulation is created: the form, with the defaults, or with the settings
 * of the simulation the address names. Those are fetched first, since the form starts with them.
 */
export function NewSimulationPage() {
  const [parameters] = useSearchParams()
  const from = parameters.get(COPY_OF)?.trim() || undefined
  const copied = useQuery({
    ...getApiSimulationsByIdOptions({ path: { id: from ?? '' } }),
    enabled: from !== undefined,
  })

  if (from !== undefined && copied.isPending) {
    return (
      <div
        className="flex max-w-4xl flex-col gap-4"
        aria-busy="true"
        aria-label="Loading the settings"
      >
        <Skeleton className="h-9 w-64" />
        <Skeleton className="h-64 w-full" />
      </div>
    )
  }
  // Only when the settings could never be fetched. Once the form has them, they are fetched again
  // now and then, as when the window gets the focus back, and that can fail: the simulation may
  // have been removed, or the server be gone. The form is then kept as it is, with what was typed
  // into it; it has all it needs from the simulation already.
  if (from !== undefined && copied.error && !copied.data) {
    // The form is still of use: it starts with the defaults, and says why.
    return (
      <div className="flex flex-col gap-6">
        <Alert variant="destructive" className="max-w-4xl">
          <AlertTitle>The settings of simulation {from.slice(0, 8)} could not be copied</AlertTitle>
          <AlertDescription>
            {describeFailure(copied.error)} The form starts with the usual settings.
          </AlertDescription>
        </Alert>
        <SimulationForm />
      </div>
    )
  }
  // Another simulation to copy is another form: what was typed into the one before is not kept.
  return <SimulationForm key={copied.data?.id ?? 'new'} copied={copied.data} />
}
