// Writes the demo data as a Track JSON export (to import from the profile screen): node --experimental-strip-types scripts/demo-export.ts > demo.json
// A date as argument (2026-12-16T15:00:00+01:00) ends the data on that day instead of today.
import { demoSnapshot } from "../src/domain/demo.ts";
import { toExportJson } from "../src/domain/snapshot.ts";

const [date] = process.argv.slice(2);
process.stdout.write(toExportJson(demoSnapshot(date ? Date.parse(date) : Date.now())));
