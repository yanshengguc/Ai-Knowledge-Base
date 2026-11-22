export function attemptDraftKey(userId: number, recordId: number) {
  return `aikb.learning.reanswer.v1:${userId}:${recordId}`
}
