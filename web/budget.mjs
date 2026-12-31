import { readdirSync, readFileSync } from 'node:fs'
import { gzipSync } from 'node:zlib'

// Keep lazy chart assets in the budget. Users load those on the first monitored workspace.
const totals = { js: 0, css: 0 }
for (const file of readdirSync('dist/assets')) {
  const extension = file.split('.').at(-1)
  if (Object.hasOwn(totals, extension))
    totals[extension] += gzipSync(readFileSync('dist/assets/' + file)).length
}
for (const [extension, kib] of Object.entries({ js: 400, css: 12 })) {
  console.log(extension, totals[extension], 'gzip bytes')
  if (!totals[extension] || totals[extension] > kib * 1024)
    throw Error('Missing or oversized ' + extension + ' bundle')
}
