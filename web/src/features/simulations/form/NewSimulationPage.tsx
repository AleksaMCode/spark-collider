import { useMutation } from '@tanstack/react-query'
import { type FormEvent, useRef, useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { isApiError } from '@/api/errors'
import { postApiSimulationsMutation } from '@/api/generated/@tanstack/react-query.gen'
import type { DecayMode, SourceSpec } from '@/api/generated/types.gen'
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

/** The form that creates a simulation. */
export function NewSimulationPage() {
  const navigate = useNavigate()
  const [values, setValues] = useState(initialValues)
  const [problems, setProblems] = useState<Record<string, string>>({})
  const [refusal, setRefusal] = useState<string>()
  // The values the last request was made of. They can be changed while it is on its way.
  const sent = useRef<FormValues>(values)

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
      for (const { field, message } of failure.problems) {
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
    const found = problemsIn(values)
    setProblems(found)
    if (Object.keys(found).length === 0) {
      sent.current = values
      // The new simulation is opened only while the form is still there: whoever left it while
      // it was being sent is not taken back. Given here and not to useMutation, which would
      // still do it after the form is gone.
      create.mutate(
        { body: toSpec(values) },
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
          It starts with the settings the simulation uses by itself. It waits in the queue until it
          is its turn to run.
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
