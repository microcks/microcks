<script lang="ts">
  import type { WorkflowDocument, StepStatus, Workflow, WorkflowRun } from '#lib/workflows/types.js';
  import { sourceColor } from '#lib/workflows/source-color.js';

  interface Props {
    workflow: Workflow;
    document: WorkflowDocument;
    run?: WorkflowRun;
  }
  let { workflow, document, run }: Props = $props();

  type Dot = 'ok' | 'ko' | 'skip' | 'never';
  const DOT_OF: Record<StepStatus, Dot> = { passed: 'ok', failed: 'ko', 'not-run': 'skip' };
  const WORD: Record<Dot, string> = { ok: 'passed', ko: 'failed', skip: 'not reached', never: 'never run' };
  const SPACING = 22;
  const PADX = 6;
  const LANE_GAP = 12;
  const LANE_Y0 = 7;

  interface Lane { left: number; top: number; width: number; color: string; dashed: boolean }
  interface Link { left: number; top: number; height: number }
  interface DotPos { left: number; top: number; state: Dot }

  /** One lane per source, one dot per step coloured by the run result; dependsOn steps join parallel branches. */
  const thumb = $derived.by(() => {
    const steps = workflow.steps;
    const stateOf = (i: number): Dot => {
      const result = run?.steps[i];
      return result ? DOT_OF[result.status] : 'never';
    };
    const parallel = steps.some((s) => s.dependsOn?.length);
    const runLead = run ? `Run #${run.number}: ` : 'Never run: ';
    let lanes: Lane[];
    let links: Link[];
    let dots: DotPos[];
    let width: number;
    let height: number;
    let label: string;

    if (parallel) {
      const col: Record<string, number> = {};
      const rowsInCol: Record<number, number> = {};
      const raw = steps.map((s) => {
        const c = s.dependsOn?.length ? Math.max(...s.dependsOn.map((id) => col[id] ?? 0)) + 1 : 0;
        col[s.stepId] = c;
        rowsInCol[c] = (rowsInCol[c] ?? 0) + 1;
        return { c, r: (rowsInCol[c] ?? 1) - 1 };
      });
      const maxRows = Math.max(...Object.values(rowsInCol));
      const pos = raw.map((p) => ({ c: p.c, r: rowsInCol[p.c] === 1 ? (maxRows - 1) / 2 : p.r }));
      const nCols = Math.max(...pos.map((p) => p.c)) + 1;
      width = PADX * 2 + (nCols - 1) * SPACING;
      // Each dependsOn is drawn as itself: from the step it waits for, across to the column before it, then down or
      // up to its row. Fan-out (one step, then several in parallel) and fan-in (several, then one) both read right.
      const xOf = (i: number) => PADX + (pos[i]?.c ?? 0) * SPACING;
      const yOf = (i: number) => LANE_Y0 + (pos[i]?.r ?? 0) * LANE_GAP;
      const indexOf = new Map(steps.map((s, i) => [s.stepId, i]));
      lanes = [];
      links = [];
      steps.forEach((s, b) => {
        const { color, linked } = sourceColor(document, s.sourceName);
        for (const dep of s.dependsOn ?? []) {
          const a = indexOf.get(dep);
          if (a === undefined) continue;
          const joinX = xOf(b) - SPACING / 2;
          lanes.push({ left: xOf(a), top: yOf(a) - 1, width: joinX - xOf(a), color, dashed: !linked });
          lanes.push({ left: joinX, top: yOf(b) - 1, width: xOf(b) - joinX, color, dashed: !linked });
          if (yOf(a) !== yOf(b)) links.push({ left: joinX, top: Math.min(yOf(a), yOf(b)), height: Math.abs(yOf(b) - yOf(a)) });
        }
      });
      dots = steps.map((_, i) => ({ left: PADX + (pos[i]?.c ?? 0) * SPACING - 5, top: LANE_Y0 + (pos[i]?.r ?? 0) * LANE_GAP - 5, state: stateOf(i) }));
      height = LANE_Y0 * 2 + (maxRows - 1) * LANE_GAP;
      const firsts = steps.filter((s) => !s.dependsOn?.length).map((s) => s.stepId);
      const thens = steps.filter((s) => s.dependsOn?.length);
      label =
        `${steps.length} steps: ${firsts.join(', ')} in parallel, then ${thens.map((s) => s.stepId).join(', ')}. ` +
        runLead +
        steps.map((s, i) => `${s.stepId}${s.dependsOn?.length ? ` (dependsOn ${s.dependsOn.join(', ')})` : ''} ${WORD[stateOf(i)]}`).join(', ') +
        '.';
    } else {
      const keys: string[] = [];
      for (const s of steps) if (!keys.includes(s.sourceName)) keys.push(s.sourceName);
      const laneY = (k: string) => LANE_Y0 + keys.indexOf(k) * LANE_GAP;
      width = PADX * 2 + (steps.length - 1) * SPACING;
      height = LANE_Y0 * 2 + (keys.length - 1) * LANE_GAP;
      lanes = keys.map((k) => {
        const { color, linked } = sourceColor(document, k);
        return { left: 0, top: laneY(k) - 1, width, color, dashed: !linked };
      });
      dots = steps.map((s, i) => ({ left: PADX + i * SPACING - 5, top: laneY(s.sourceName) - 5, state: stateOf(i) }));
      links = [];
      for (let i = 0; i < steps.length - 1; i++) {
        const a = steps[i]?.sourceName ?? '';
        const b = steps[i + 1]?.sourceName ?? '';
        if (a !== b) links.push({ left: PADX + i * SPACING + SPACING / 2, top: Math.min(laneY(a), laneY(b)), height: Math.abs(laneY(b) - laneY(a)) });
      }
      label =
        `${steps.length} steps on ${keys.length} ${keys.length === 1 ? 'lane' : 'lanes'} (${keys.join(', ')}). ` +
        runLead +
        steps.map((s, i) => `${s.stepId} ${WORD[stateOf(i)]}`).join(', ') +
        '.';
    }
    return { lanes, links, dots, width, height, label };
  });
  const disabled = $derived(!workflow.runnability.runnable);
</script>

<span role="img" aria-label={thumb.label} class="wf-loom-thumb" style="width:{thumb.width}px;height:{thumb.height}px">
  {#each thumb.lanes as l, i (i)}
    <span aria-hidden="true" class="wf-loom-lane" data-dashed={l.dashed ? '' : undefined} data-disabled={disabled ? '' : undefined} style="left:{l.left}px;top:{l.top}px;width:{l.width}px;--lane:{l.color}"></span>
  {/each}
  {#each thumb.links as l, i (i)}
    <span aria-hidden="true" class="wf-loom-link" style="left:{l.left}px;top:{l.top}px;height:{l.height}px"></span>
  {/each}
  {#each thumb.dots as d, i (i)}
    <span aria-hidden="true" class="wf-loom-dot" data-state={d.state} style="left:{d.left}px;top:{d.top}px"></span>
  {/each}
</span>
