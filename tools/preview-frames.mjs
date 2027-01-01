// Offline only. Read filtered gfxinfo lines, never device identifiers or UI dumps.
import { readFileSync } from "node:fs";
import { pathToFileURL } from "node:url";

export function compareFrames(input) {
  const baseline = { Main: [76, 356], VeeOrb: [10, 780] };
  const results = {};
  let name, total;
  for (const row of input.split(/\r?\n/).map(s => s.trim())) {
    if (row.startsWith("Window:")) {
      name = row.includes("VeeOrb") ? "VeeOrb" :
        /app\.vee\/app\.vee\.Main\b/.test(row) ? "Main" : undefined;
      total = undefined;
      continue;
    }
    if (!name) continue;
    const frames = /^Total frames rendered:\s*(\d+)$/.exec(row);
    if (frames) total = Number(frames[1]);
    const late = /^Janky frames:\s*(\d+)\b/.exec(row);
    if (!late) continue;
    const count = Number(late[1]);
    if (results[name] || total === undefined || count > total)
      throw Error("Check counters or repeated windows for " + name);
    const [oldLate, oldTotal] = baseline[name];
    const rate = total ? 100 * count / total : null;
    results[name] = {
      frames: total, late: count,
      percent: rate === null ? null : +rate.toFixed(2),
      changeInPercentagePointsVs038: rate === null ? null :
        +(rate - 100 * oldLate / oldTotal).toFixed(2)
    };
    name = undefined;
  }
  if (!results.VeeOrb || !results.Main) throw Error("Missing Main or VeeOrb counters");
  return results;
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href)
  console.table(compareFrames(readFileSync(0, "utf8")));
