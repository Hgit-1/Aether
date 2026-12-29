import * as fs from "node:fs/promises";
import * as path from "node:path";
import { randomUUID } from "node:crypto";

// Pi names its files with ISO timestamps; older Aether restores used epoch millis.
// Compare instants, not strings, and never match a suffix of another session ID.
export async function latestSessionFile(directory: string, id: string): Promise<string | undefined> {
  let entries;
  try {
    entries = await fs.readdir(directory, { withFileTypes: true });
  } catch (error) {
    if ((error as NodeJS.ErrnoException).code === "ENOENT") return undefined;
    throw error;
  }
  let newest = -Infinity;
  let selected: string | undefined;
  for (const entry of entries) {
    if (!entry.isFile()) continue;
    const separator = entry.name.indexOf("_");
    if (separator < 0 || entry.name.slice(separator + 1) !== `${id}.jsonl`) continue;
    const prefix = entry.name.slice(0, separator);
    const millis = /^\d{13}$/.test(prefix) ? Number(prefix) : Date.parse(
      prefix.replace(/T(\d\d)-(\d\d)-(\d\d)-(\d{3})Z$/, "T$1:$2:$3.$4Z"),
    );
    if (millis > newest) {
      newest = millis;
      selected = path.join(directory, entry.name);
    }
  }
  return selected;
}

export function validateTranscript(jsonl: string, id: string): void {
  if (!id || /[\\/\0\r\n]/.test(id)) throw new Error("Invalid Pi session ID.");
  const ids = new Set<string>();
  const lines = jsonl.split(/\r?\n/);
  for (const [index, line] of lines.entries()) {
    if (index > 0 && !line.trim()) continue;
    let record;
    try {
      record = JSON.parse(line);
    } catch {
      throw new Error(`Invalid Pi JSONL at line ${index + 1}.`);
    }
    if (index === 0) {
      if (record?.type !== "session" || record.id !== id) throw new Error("Pi JSONL header/session id mismatch.");
      continue;
    }
    if (!isTranscriptEntry(record, ids)) {
      throw new Error(`Invalid Pi JSONL entry at line ${index + 1}.`);
    }
    ids.add(record.id);
  }
}

function isTranscriptEntry(entry: Record<string, unknown> | null, ids: Set<string>): boolean {
  if (!entry || typeof entry.type !== "string" || entry.type === "session") return false;
  if (typeof entry.id !== "string" || !entry.id || ids.has(entry.id)) return false;
  if (entry.parentId != null && (typeof entry.parentId !== "string" || !ids.has(entry.parentId))) return false;
  if (entry.type !== "message") return true;
  const message = entry.message as { role?: unknown } | undefined;
  return typeof message?.role === "string";
}

export async function persistImportedTranscript(directory: string, id: string, jsonl: string): Promise<string> {
  validateTranscript(jsonl, id);
  await fs.mkdir(directory, { recursive: true });
  const target = path.join(directory, `${new Date().toISOString().replace(/[:.]/g, "-")}_${id}.jsonl`);
  const temporary = `${target}.tmp-${randomUUID()}`;
  try {
    await fs.writeFile(temporary, jsonl.endsWith("\n") ? jsonl : `${jsonl}\n`, { flag: "wx", mode: 0o600, flush: true });
    await fs.rename(temporary, target);
  } finally {
    await fs.rm(temporary, { force: true });
  }
  return target;
}
