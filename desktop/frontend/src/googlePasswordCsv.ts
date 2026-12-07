import type { PasswordEntry } from "./types";
import { newId } from "./types";

export const GOOGLE_CSV_HEADER = "name,url,username,password,note";

export interface GoogleCsvParseResult {
  entries: PasswordEntry[];
  skippedEmpty: number;
}

export interface VaultMergePlan {
  toAdd: PasswordEntry[];
  duplicateCount: number;
}

function escapeCell(value: string): string {
  if (/[",\r\n]/.test(value)) {
    return `"${value.replace(/"/g, '""')}"`;
  }
  return value;
}

export function normalizeExportUrl(rawUrl: string): string {
  const u = rawUrl.trim();
  if (!u) return "";
  if (u.includes("://")) return u;
  return !u.includes(" ") && u.includes(".") ? `https://${u}` : u;
}

export function normalizeHost(rawUrl: string): string {
  const u = rawUrl.trim();
  if (!u) return "";
  if (u.toLowerCase().startsWith("android://")) {
    const atIdx = u.indexOf("@");
    if (atIdx >= 0) {
      const pkg = u.slice(atIdx + 1).replace(/\/+$/, "");
      if (pkg) return pkg.toLowerCase();
    }
  }
  const withoutScheme = u.includes("://") ? u.slice(u.indexOf("://") + 3) : u;
  const hostPort = withoutScheme.split(/[/?#]/)[0] || "";
  return hostPort.split(":")[0].replace(/^www\./i, "").toLowerCase();
}

export function parseRfc4180Rows(raw: string): string[][] {
  const text = raw.replace(/^\uFEFF/, "");
  const rows: string[][] = [];
  let row: string[] = [];
  let field = "";
  let inQuotes = false;
  let i = 0;

  while (i < text.length) {
    const ch = text[i];
    if (inQuotes) {
      if (ch === '"') {
        if (i + 1 < text.length && text[i + 1] === '"') {
          field += '"';
          i += 2;
        } else {
          inQuotes = false;
          i++;
        }
      } else {
        field += ch;
        i++;
      }
    } else if (ch === '"') {
      if (field.length === 0) {
        inQuotes = true;
      } else {
        field += ch;
      }
      i++;
    } else if (ch === ",") {
      row.push(field);
      field = "";
      i++;
    } else if (ch === "\r") {
      row.push(field);
      field = "";
      rows.push(row);
      row = [];
      i += i + 1 < text.length && text[i + 1] === "\n" ? 2 : 1;
    } else if (ch === "\n") {
      row.push(field);
      field = "";
      rows.push(row);
      row = [];
      i++;
    } else {
      field += ch;
      i++;
    }
  }

  if (field.length > 0 || row.length > 0) {
    row.push(field);
    rows.push(row);
  }
  return rows;
}

function findCol(headers: string[], candidates: string[]): number {
  for (const c of candidates) {
    const idx = headers.indexOf(c);
    if (idx >= 0) return idx;
  }
  return -1;
}

export function exportGooglePasswordsCsv(entries: PasswordEntry[]): string {
  const lines = [GOOGLE_CSV_HEADER];
  for (const e of entries) {
    lines.push(
      [
        escapeCell((e.title || "").trim()),
        escapeCell(normalizeExportUrl(e.url || "")),
        escapeCell((e.username || "").trim()),
        escapeCell(e.password || ""),
        escapeCell(e.notes || ""),
      ].join(","),
    );
  }
  return lines.join("\r\n") + "\r\n";
}

export function parseGooglePasswordsCsv(rawCsv: string): GoogleCsvParseResult {
  const rows = parseRfc4180Rows(rawCsv);
  if (rows.length === 0) {
    throw new Error("The CSV file is empty.");
  }

  const headerRow = rows[0].map((h) => h.trim().toLowerCase());
  const nameIdx = findCol(headerRow, ["name", "title", "site", "service", "website name", "account"]);
  const urlIdx = findCol(headerRow, ["url", "website", "origin", "uri", "hostname", "domain"]);
  const userIdx = findCol(headerRow, ["username", "user", "login", "email", "login_username", "user name"]);
  const passIdx = findCol(headerRow, ["password", "pass", "login_password", "secret"]);
  const noteIdx = findCol(headerRow, ["note", "notes", "extra", "comment", "comments", "description"]);

  const hasHeader = passIdx >= 0 && (urlIdx >= 0 || nameIdx >= 0 || userIdx >= 0);
  const dataRows = hasHeader ? rows.slice(1) : rows;
  const cName = hasHeader ? nameIdx : 0;
  const cUrl = hasHeader ? urlIdx : 1;
  const cUser = hasHeader ? userIdx : 2;
  const cPass = hasHeader ? passIdx : 3;
  const cNote = hasHeader ? noteIdx : 4;

  const now = Date.now();
  const entries: PasswordEntry[] = [];
  let skippedEmpty = 0;

  for (const row of dataRows) {
    if (row.every((c) => !c.trim())) continue;
    const rawName = (cName >= 0 ? row[cName] || "" : "").trim();
    const rawUrl = (cUrl >= 0 ? row[cUrl] || "" : "").trim();
    const rawUser = (cUser >= 0 ? row[cUser] || "" : "").trim();
    const rawPass = cPass >= 0 ? row[cPass] || "" : "";
    const rawNote = (cNote >= 0 ? row[cNote] || "" : "").trim();

    if (!rawPass) {
      skippedEmpty++;
      continue;
    }

    const title = rawName || normalizeHost(rawUrl) || rawUser || "Imported login";
    entries.push({
      id: newId("pw"),
      title,
      username: rawUser,
      password: rawPass,
      url: rawUrl,
      notes: rawNote,
      createdAt: now,
      updatedAt: now,
    });
  }

  return { entries, skippedEmpty };
}

function dedupeKey(e: PasswordEntry): string {
  const site = normalizeHost(e.url || "") || (e.title || "").trim().toLowerCase();
  return `${site}\u0000${(e.username || "").trim().toLowerCase()}\u0000${e.password || ""}`;
}

/** Plans a non-destructive merge: existing entries are never deleted or overwritten. */
export function planVaultMerge(existing: PasswordEntry[], incoming: PasswordEntry[]): VaultMergePlan {
  const seen = new Set(existing.map(dedupeKey));
  const toAdd: PasswordEntry[] = [];
  let duplicateCount = 0;

  for (const item of incoming) {
    const key = dedupeKey(item);
    if (seen.has(key)) {
      duplicateCount++;
    } else {
      seen.add(key);
      toAdd.push(item);
    }
  }

  return { toAdd, duplicateCount };
}
