import type { LoomDrop } from './loom-model.js';

/** The drops of a thread that land in one column of the loom, drawn as one pill. */
export interface StackedDrop {
  /** Column of the loom the pill is centred on. */
  column: number;
  /** The consumers of the value in that column: step ids, or `$outputs`. */
  to: string[];
  /** What the pill says: the label, with ×n when several consumers use the value the same way. */
  label: string;
  idle: boolean;
  bad?: string;
}

/**
 * Groups the drops of a thread by column: steps that run in parallel share a column, and their pills would be drawn
 * on top of each other. A drop that went wrong (`bad`) keeps a pill of its own, since it says what was received.
 */
export function stackDrops(drops: readonly LoomDrop[], columnOf: (to: string) => number): StackedDrop[] {
  const out: StackedDrop[] = [];
  const labels = new Map<StackedDrop, string[]>();
  for (const d of drops) {
    const column = columnOf(d.to);
    if (d.bad) {
      out.push({ column, to: [d.to], label: `${d.label} · got ${d.bad}`, idle: !!d.idle, bad: d.bad });
      continue;
    }
    let pill = out.find((p) => p.column === column && !p.bad);
    if (!pill) {
      pill = { column, to: [], label: '', idle: true };
      out.push(pill);
      labels.set(pill, []);
    }
    pill.to.push(d.to);
    pill.idle &&= !!d.idle;
    labels.get(pill)!.push(d.label);
  }
  for (const [pill, all] of labels) {
    const unique = [...new Set(all)];
    pill.label = unique.length === 1 && all.length > 1 ? `${unique[0]} ×${all.length}` : unique.join(', ');
  }
  return out;
}
