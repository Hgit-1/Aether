import * as fs from "node:fs/promises";
import * as path from "node:path";
import { createHash, randomUUID } from "node:crypto";

function currentPointer(directory: string, id: string): string {
  const key = createHash("sha256").update(id).digest("hex");
  return path.join(directory, ".aether-current", key);
}

// The pointer contains a generation only, never a caller-supplied path.
function generationFile(directory: string, id: string, generation: string): string {
  if (!/^[a-f0-9-]{36}$/.test(generation) || /[\\/\0\r\n]/.test(id)) {
    throw new Error("Invalid current Pi session version.");
  }
  return path.join(directory, `restore-${generation}_${id}.jsonl`);
}

async function readGeneration(directory: string, id: string): Promise<string | undefined> {
  try {
    return await fs.readFile(currentPointer(directory, id), "utf8");
  } catch (error) {
    if ((error as NodeJS.ErrnoException).code === "ENOENT") return undefined;
    throw error;
  }
}

// null means explicitly deleted; undefined means no history was ever found.
export async function latestSessionFile(directory: string, id: string): Promise<string | null | undefined> {
  const generation = await readGeneration(directory, id);
  if (generation !== undefined) {
    const file = generationFile(directory, id, generation);
    // Never silently resume an older branch when the committed file is damaged.
    try {
      if (!(await fs.lstat(file)).isFile()) throw new Error("Invalid current Pi session file.");
    } catch (error) {
      if ((error as NodeJS.ErrnoException).code !== "ENOENT") throw error;
      const marker = await fs.stat(`${file}.deleted`).catch(() => undefined);
      if (marker?.isFile()) return null;
      throw new Error("Current Pi session file is missing.");
    }
    return file;
  }
  return latestLegacyFile(directory, id);
}

// Compare ISO and epoch names as instants only for pre-index conversations.
async function latestLegacyFile(directory: string, id: string): Promise<string | undefined> {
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
    if (prefix.startsWith("restore-")) continue; // uncommitted or retired generation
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

// Keep a per-generation tombstone: deleting the selected restore must not
// resurrect legacy history, nor hide a concurrent import of the same ID.
export async function deleteSessionFile(file: string, id: string): Promise<boolean> {
  const name = path.basename(file);
  const separator = name.indexOf("_");
  if (separator < 0 || name.slice(separator + 1) !== `${id}.jsonl`) {
    throw new Error("Refusing to delete a Pi session file that does not match the session id.");
  }
  if (name.startsWith("restore-")) {
    await fs.writeFile(`${file}.deleted`, "", { flag: "a", mode: 0o600 });
  }
  try {
    await fs.unlink(file);
    return true;
  } catch (error) {
    if ((error as NodeJS.ErrnoException).code === "ENOENT") return false;
    throw error;
  }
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
  const pointer = currentPointer(directory, id);
  const generation = randomUUID();
  const target = generationFile(directory, id, generation);
  const temporary = `${pointer}.${generation}.tmp`;
  await fs.mkdir(path.dirname(pointer), { recursive: true, mode: 0o700 });
  // Only the final pointer rename publishes this generation to readers.
  // A failed import leaves both the previous pointer and its transcript intact.
  const handle = await fs.open(target, "wx", 0o600);
  try {
    try {
      await handle.writeFile(jsonl.endsWith("\n") ? jsonl : `${jsonl}\n`);
      await handle.sync();
    } finally {
      await handle.close();
    }
    await syncDirectory(directory);
    await fs.writeFile(temporary, generation, { flag: "wx", mode: 0o600, flush: true });
    await fs.rename(temporary, pointer);
  } catch (error) {
    await Promise.allSettled([fs.unlink(temporary), fs.unlink(target)]);
    throw error;
  }
  await syncDirectory(path.dirname(pointer));
  return target;
}

async function syncDirectory(directory: string): Promise<void> {
  const handle = await fs.open(directory, "r");
  try { await handle.sync(); } finally { await handle.close(); }
}
