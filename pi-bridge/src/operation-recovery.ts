import { createHash, randomUUID } from "node:crypto";
import * as fs from "node:fs/promises";
import * as path from "node:path";

// Accept legacy reviewed/repeatAllowed receipts so old installs can upgrade in place.
type RecoveryState = "pending" | "received" | "interrupted" | "reviewed" | "repeatAllowed";
interface Operation {
  id: string;
  tool: string;
  startedAt: number;
  state: RecoveryState;
}

interface JournalWarning { damaged: number; unreadable: number }
const inFlight = new Set<string>();
const keepReceipts = 100;
const idPattern = /^[a-f0-9-]{36}$/;
const digest = (value: string): string => createHash("sha256").update(value).digest("hex");

export class OperationRecovery {
  constructor(private readonly directory: string) {}

  static forSession(sessionDirectory: string, sessionId: string): OperationRecovery {
    return new OperationRecovery(path.join(sessionDirectory, ".aether-operations", digest(sessionId)));
  }

  private file(id: string) { return path.join(this.directory, `${id}.json`); }

  private async persist(operation: Operation): Promise<void> {
    await fs.mkdir(this.directory, { recursive: true, mode: 0o700 });
    const file = this.file(operation.id);
    const tmp = `${file}.${randomUUID()}.tmp`;
    const handle = await fs.open(tmp, "wx", 0o600);
    try {
      try {
        await handle.writeFile(JSON.stringify(operation));
        await handle.sync();
      } finally {
        await handle.close();
      }
      await fs.rename(tmp, file);
      const directory = await fs.open(this.directory, "r");
      try { await directory.sync(); } finally { await directory.close(); }
    } finally {
      await fs.rm(tmp, { force: true }).catch(() => {});
    }
  }

  async withReceipt<T>(tool: string, execute: () => Promise<T>, signal?: AbortSignal): Promise<T> {
    if (signal?.aborted) throw new Error("Tool cancelled before dispatch.");
    const operation: Operation = { id: randomUUID(), tool, startedAt: Date.now(), state: "pending" };
    inFlight.add(operation.id);
    try {
      await this.persist(operation);
      if (signal?.aborted) {
        await this.persist({ ...operation, state: "received" });
        throw new Error("Tool cancelled before dispatch.");
      }
      // A thrown operation might have mutated state before throwing. Keep
      // its record pending unless an actual tool receipt comes back.
      const result = await execute();
      if (!signal?.aborted) {
        await this.persist({ ...operation, state: "received" });
        void this.prune().catch(() => {});
      }
      return result;
    } finally {
      inFlight.delete(operation.id);
    }
  }

  private async readReceipt(file: string, warning?: JournalWarning): Promise<Operation | null> {
    const source = path.join(this.directory, file);
    let contents: string;
    try {
      contents = await fs.readFile(source, "utf8");
    } catch (error) {
      // Pruning may remove a terminal receipt between readdir and readFile.
      if (warning && (error as NodeJS.ErrnoException).code !== "ENOENT") warning.unreadable++;
      return null;
    }
    try {
      const { id, tool, startedAt, state } = JSON.parse(contents) as Operation;
      if (id === file.slice(0, -5) && typeof tool === "string" && Number.isFinite(startedAt) &&
          ["pending", "received", "interrupted", "reviewed", "repeatAllowed"].includes(state)) {
        return { id, tool, startedAt, state };
      }
    } catch { /* Invalid JSON: preserve the original for diagnostics, never emit its contents. */ }
    // Only quarantine during a foreground scan so background pruning cannot hide warnings.
    if (warning) {
      warning.damaged++;
      try { await fs.rename(source, `${source}.${randomUUID()}.corrupt`); }
      catch { warning.unreadable++; }
    }
    return null;
  }

  private async records(warning?: JournalWarning): Promise<Operation[]> {
    let files: string[];
    try { files = await fs.readdir(this.directory); }
    catch (error) {
      if ((error as NodeJS.ErrnoException).code === "ENOENT") return [];
      throw error;
    }
    const candidates = files.filter(file => file.endsWith(".json") && idPattern.test(file.slice(0, -5)));
    const rows: Operation[] = [];
    for (let start = 0; start < candidates.length; start += 16) {
      const batch = candidates.slice(start, start + 16);
      const results = await Promise.all(batch.map(file => this.readReceipt(file, warning)));
      for (const row of results) if (row) rows.push(row);
    }
    return rows;
  }

  private async prune(): Promise<void> {
    const terminal = (await this.records()).filter(row => row.state !== "pending").sort((a, b) => b.startedAt - a.startedAt);
    await Promise.all(terminal.slice(keepReceipts).map(row => fs.rm(this.file(row.id), { force: true })));
  }

  async noticeInterrupted(onWarning?: (warning: JournalWarning) => void): Promise<number> {
    // The journal is advisory between turns. An interrupted receipt must never
    // prevent the next explicitly submitted instruction from reaching the model.
    const warning = { damaged: 0, unreadable: 0 };
    const rows = await this.records(warning).catch(() => {
      warning.unreadable++;
      return [];
    });
    const missing = rows.filter(row => row.state === "pending" && !inFlight.has(row.id));
    if (missing.length > 0) {
      const saved = await Promise.allSettled(missing.map(row => this.persist({ ...row, state: "interrupted" })));
      warning.unreadable += saved.filter(result => result.status === "rejected").length;
      void this.prune().catch(() => {});
    }
    if (warning.damaged || warning.unreadable) onWarning?.(warning);
    return missing.length;
  }
}
