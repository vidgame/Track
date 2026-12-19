// Writes the demo data as a Track JSON export (to import from the profile screen): node --experimental-strip-types scripts/demo-export.ts > demo.json
import { demoSnapshot } from "../src/domain/demo.ts";
import { toExportJson } from "../src/domain/snapshot.ts";

process.stdout.write(toExportJson(demoSnapshot()));
