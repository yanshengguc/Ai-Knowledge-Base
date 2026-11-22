import { onUnmounted, ref, watch } from 'vue'
import type { FileVO } from '@/types/api'
export interface RetryOptions { scope: () => string; post: (id:number) => Promise<FileVO>; get: (id:number) => Promise<FileVO>; refresh: () => void; intervalMs?:number; maxPolls?:number }
interface Run { id:number; generation:number; scope:string; polls:number; failures:number }
export function useFileIndexRetry(options: RetryOptions) {
  const states=ref<Record<number,{busy:boolean;paused:boolean;unknown:boolean}>>({})
  const runs=new Map<number,Run>(), timers=new Map<number,ReturnType<typeof setTimeout>>()
  let generation=0, alive=true
  const current=(run:Run)=>alive && run.generation===generation && run.scope===options.scope() && runs.get(run.id)===run
  function reset() { generation++;timers.forEach(clearTimeout);timers.clear();runs.clear();states.value={} }
  watch(options.scope,reset,{flush:'sync'})
  onUnmounted(()=>{alive=false;reset()})
  function start(id:number) { const run={id,generation,scope:options.scope(),polls:0,failures:0};runs.set(id,run);states.value[id]={busy:true,paused:false,unknown:false};return run }
  function pause(run:Run) { if(current(run))states.value[run.id]={...states.value[run.id]!,busy:false,paused:true} }
  function schedule(run:Run) { if(current(run))timers.set(run.id,setTimeout(()=>{timers.delete(run.id);void poll(run)},options.intervalMs??2000)) }
  async function poll(run:Run) {
    if(!current(run))return
    try {
      run.polls++;const file=await options.get(run.id);if(!current(run))return
      run.failures=0
      if(file.status==='PROCESSING'&&file.indexRetryAllowed) {
        options.refresh();pause(run);return
      }
      if(file.status==='SUCCESS'||file.status==='FAILED') {
        states.value[run.id]={busy:false,paused:false,unknown:false};runs.delete(run.id);options.refresh();return
      }
    } catch { if(!current(run))return;run.failures++ }
    if(run.failures>=3||run.polls>=(options.maxPolls??150))pause(run);else schedule(run)
  }
  async function retry(file:FileVO) {
    const state=states.value[file.id]
    const recovery=file.status==='PROCESSING'&&file.indexRetryAllowed
    if(!alive||!file.indexRetryAllowed||(!recovery&&file.status!=='FAILED')||state?.busy||(state?.paused&&!recovery))return
    const run=start(file.id)
    try {
      const accepted=await options.post(file.id);if(!current(run))return
      options.refresh()
      if(accepted.status==='SUCCESS') {states.value[file.id]={busy:false,paused:false,unknown:false};runs.delete(file.id);return}
    } catch { if(!current(run))return;states.value[file.id]!.unknown=true }
    // A failed/timeout POST has an unknown outcome: only GET can follow, never an automatic POST.
    await poll(run)
  }
  async function requery(id:number) {
    if(!alive||states.value[id]?.busy)return
    const run=runs.get(id)??start(id);run.polls=0;run.failures=0
    states.value[id]={busy:true,paused:false,unknown:states.value[id]?.unknown??false}
    await poll(run)
  }
  return { states, retry, requery }
}
