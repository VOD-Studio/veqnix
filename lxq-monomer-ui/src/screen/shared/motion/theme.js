export function getMotionTheme() {
  return globalThis.document?.documentElement?.dataset.portalTheme ?? 'ink'
}
