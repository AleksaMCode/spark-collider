/** Says whether what is on screen is being kept up to date as things happen. */
export function LiveSign({ connected }: { connected: boolean }) {
  return (
    <span className="flex items-center gap-2 text-xs text-muted-foreground" role="status">
      <span
        aria-hidden
        className={`size-2 rounded-full ${connected ? 'bg-emerald-500' : 'bg-muted-foreground/40'}`}
      />
      {connected ? 'Live' : 'Not connected'}
    </span>
  )
}
