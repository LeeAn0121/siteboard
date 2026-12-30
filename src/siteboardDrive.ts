const scope = "https://www.googleapis.com/auth/drive.file";
const driveEndpoint = "https://www.googleapis.com/drive/v3/files";

type TokenClient = { requestAccessToken(options?: {prompt: string}): void };
type Identity = {
  initTokenClient(config: {
    client_id: string;
    scope: string;
    include_granted_scopes: boolean;
    login_hint?: string;
    callback: (result: {access_token?: string; scope?: string; expires_in?: string | number; error?: string}) => void;
    error_callback: (error: {type: string}) => void;
  }): TokenClient;
};
function identity() {
  return (window as Window & {google?: {accounts?: {oauth2?: Identity}}}).google?.accounts?.oauth2;
}

export async function loadIdentity() {
  if (identity()) return;
  await new Promise<void>((resolve, reject) => {
    const script = document.createElement("script");
    script.src = "https://accounts.google.com/gsi/client";
    script.async = true;
    script.onload = () => identity() ? resolve() : reject(new Error("Google 로그인 구성 요소를 시작하지 못했습니다."));
    script.onerror = () => { script.remove(); reject(new Error("Google 로그인 구성 요소를 불러오지 못했습니다.")); };
    document.head.append(script);
  });
}

const webClientId = "618431340218-qmidkfo7t30333l772s67grjmtfdan5l.apps.googleusercontent.com";
const accountKey = "siteboard.drive.account";
type Access = {token: string; expiresAt: number};
const sessionKey = "siteboard.drive.tab";
const sourceKey = "siteboard.drive.view";
const snapshotKey = "siteboard.drive.list";
const positionKey = "siteboard.drive.position";
let session: Access | undefined;

export function setDriveView(open: boolean, selectedId?: string) {
  try {
    if (open) sessionStorage.setItem(sourceKey,selectedId || "1");
    else {
      sessionStorage.removeItem(sourceKey);
      sessionStorage.removeItem(snapshotKey);
      sessionStorage.removeItem(positionKey);
    }
  } catch {}
}

export function resumeDriveView() {
  try { return sessionStorage.getItem(sourceKey); }
  catch { return false; }
}

function saveSession(access?: Access) {
  session = access;
  try {
    if (access) sessionStorage.setItem(sessionKey, JSON.stringify(access));
    else sessionStorage.removeItem(sessionKey);
  } catch {}
}

export function rememberedDriveAccount() {
  try { return localStorage.getItem(accountKey) || ""; }
  catch { return ""; }
}

export function forgetDriveAccount() {
  saveSession();
  setDriveView(false);
  try { localStorage.removeItem(accountKey); } catch {}
}

export function activeDriveAccess() {
  if (!session) {
    try {
      const stored = JSON.parse(sessionStorage.getItem(sessionKey) || "null");
      if (typeof stored?.token === "string" && Number.isFinite(stored.expiresAt)) session = stored;
    } catch {}
  }
  if (session && session.expiresAt <= Date.now() + 30_000) saveSession();
  return session;
}

export function authorizeDrive(account: string) {
  return new Promise<Access>((resolve, reject) => {
    const sdk = identity();
    if (!sdk) { reject(new Error("Google 로그인을 준비하는 중입니다.")); return; }
    sdk.initTokenClient({
      client_id:webClientId, scope, include_granted_scopes:false, login_hint:account || undefined,
      callback: result => {
        if (result.access_token && result.scope?.split(" ").includes(scope)) {
          const seconds = Number(result.expires_in);
          resolve({token:result.access_token, expiresAt:Date.now() + (seconds > 0 ? seconds : 3600) * 1000});
        }
        else reject(new Error("Google Drive 접근에 동의해야 백업을 읽을 수 있습니다."));
      },
      error_callback: error => reject(new Error(error.type === "popup_closed"
        ? "Google 로그인 창을 닫았습니다." : "Google 로그인 창을 열지 못했습니다. 팝업 차단 설정을 확인해 주세요.")),
    }).requestAccessToken({prompt:account ? "" : "select_account"});
  });
}

export async function rememberDriveAccess(access: Access) {
  saveSession(access);
  try {
    const response = await fetch("https://www.googleapis.com/drive/v3/about?fields=user(emailAddress)", {
      headers:{Authorization:`Bearer ${access.token}`}, cache:"no-store",
    });
    if (!response.ok) return "";
    const {user} = await response.json() as {user?: {emailAddress?: string}};
    const account = user?.emailAddress || "";
    if (account) {
      try { localStorage.setItem(accountKey, account); } catch {}
    }
    return account;
  } catch {
    return "";
  }
}


async function requestDrive(token: string, path: string, params: Record<string, string>, signal?: AbortSignal) {
  const url = driveEndpoint + path + "?" + new URLSearchParams(params);
  const response = await fetch(url, {headers:{Authorization:`Bearer ${token}`}, cache:"no-store", signal});
  if (response.status === 401) {
    if (session?.token === token) {
      saveSession();
      window.dispatchEvent(new Event("siteboard:drive-expired"));
    }
    throw new Error("Google 연결이 만료되었습니다. 백업 다시 불러오기를 눌러 주세요.");
  }
  if (response.status === 403) throw new Error("백업에 접근할 수 없습니다. 앱과 같은 Google 계정 및 Cloud 프로젝트인지 확인해 주세요.");
  if (!response.ok) throw new Error("Google Drive 백업을 읽지 못했습니다. 잠시 후 다시 시도해 주세요.");
  return response;
}

export type DriveFile = { id: string; name: string; createdTime?: string };
export async function listDriveBackups(token: string, signal?: AbortSignal) {
  let pageToken = "";
  do {
    const list = await requestDrive(token, "", {
      q:"trashed = false and name contains 'siteboard_sites_'", orderBy:"createdTime desc",
      fields:"nextPageToken,files(id,name,createdTime)", pageSize:"100", spaces:"drive",
      ...(pageToken ? {pageToken} : {}),
    }, signal);
    const result = await list.json() as {files?: DriveFile[]; nextPageToken?: string};
    const files = result.files?.filter(file => /^siteboard_sites_.+\.json$/.test(file.name));
    if (files?.length) return files;
    pageToken = result.nextPageToken ?? "";
  } while (pageToken);
  throw new Error("이 계정에 접근 가능한 현장 기록 백업이 없습니다. 같은 계정으로 앱에서 Google Drive 백업을 실행한 뒤 다시 연결해 주세요.");
}

export async function latestDriveBackup(token: string, signal?: AbortSignal, selected?: DriveFile) {
  const chosenId = resumeDriveView();
  const backup = selected ?? (await listDriveBackups(token, signal)).find(file => !chosenId || chosenId === "1" || file.id === chosenId);
  if (!backup) throw new Error("이전에 선택한 백업을 찾을 수 없어요. Drive에서 최신 백업을 열어 주세요.");
  const response = await requestDrive(token, "/" + encodeURIComponent(backup.id), {alt:"media"}, signal);
  const rows: unknown = await response.json();
  const records = readDriveRecords(rows, token);
  if (!records.length) throw new Error("선택한 백업에 기록이 없습니다. 다른 날짜의 백업을 선택해 주세요.");
  return {backup, records, rows};
}

// Retain just the fields used by the list and details for the lifetime of this tab.
const listFields = ["title","description","date","updatedAt","detailLocation","memo","originalFileName","extraFields","driveImageFileId"];

export function cacheDriveList({backup,rows}: Awaited<ReturnType<typeof latestDriveBackup>>) {
  try {
    sessionStorage.removeItem(snapshotKey);
    if (!Array.isArray(rows)) return false;
    const list = rows.map(row =>
      Object.fromEntries(listFields.map(key => [key,row[key]])));
    sessionStorage.setItem(snapshotKey, JSON.stringify({
      account:rememberedDriveAccount(), view:resumeDriveView(), backup, rows:list,
    }));
    return true;
  } catch { return false; }
}

export function saveDrivePosition(site: string, filters: URLSearchParams) {
  try {
    const query = new URLSearchParams(filters);
    for (const key of ["select","pdf","focus"]) query.delete(key);
    sessionStorage.setItem(positionKey,JSON.stringify({site,query:query.toString()}));
  } catch {}
}

export function cachedDriveList() {
  try {
    const view = resumeDriveView();
    if (!view) return;
    const saved = JSON.parse(sessionStorage.getItem(snapshotKey) || "null");
    if (!saved || saved.view !== view || saved.account !== rememberedDriveAccount()) return;
    const records = readDriveRecords(saved.rows, activeDriveAccess()?.token);
    if (!records.length || typeof saved.backup?.id !== "string") return;
    const position = JSON.parse(sessionStorage.getItem(positionKey) || "{}");
    return {
      backup:saved.backup as DriveFile, records, rows:saved.rows as unknown,
      site:String(position.site || ""), filters:new URLSearchParams(position.query),
    };
  } catch { return; }
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

export function readDriveRecords(value: unknown, token?: string) {
  if (!Array.isArray(value)) throw new Error("사이트보드 현장 기록 백업 형식이 올바르지 않습니다.");
  return value.map((row: unknown, index) => {
    if (!isRecord(row) || typeof row.title !== "string" || typeof row.date !== "string" || !row.date.trim()) {
      throw new Error("백업에 읽을 수 없는 기록이 있습니다.");
    }
    const text = (key: string) => typeof row[key] === "string" ? row[key] as string : "";
    const site = row.title.trim() || "현장 미지정";
    const description = text("description");
    const location = text("detailLocation");
    const driveId = text("driveImageFileId");
    let extra: unknown = row.extraFields;
    if (typeof extra === "string" && extra.trim()) {
      try { extra = JSON.parse(extra); } catch { extra = undefined; }
    }
    const custom: [string, string][] = isRecord(extra) ? Object.entries(extra)
      .filter((entry): entry is [string, string] => typeof entry[1] === "string") : [];
    const details: [string, string][] = [
      ["등록일",row.date],["마지막 수정일",text("updatedAt")],["작업 내용",description],
      ["위치",location],["메모",text("memo")],["원본파일명",text("originalFileName")], ...custom.map(([label,val]): [string,string] =>
        [label==="sb_group"?"작업 그룹":label==="sb_phase"?"작업 단계":label.startsWith("custom_") ? "추가 입력" : label,val]),
    ];
    return {
      id:index + 1, site, caption:description || site, description, location, date:row.date, memo:text("memo"),
      group:custom.find(([key])=>key==="sb_group")?.[1],phase:custom.find(([key])=>key==="sb_phase")?.[1],
      exportFields:Object.fromEntries(custom),
      fields:custom.map(([, val]) => val),
      csvDetails:details.filter(([, val]) => val.trim()),
      loadPhoto:driveId && token ? async (signal: AbortSignal) => {
        const response = await requestDrive(token, "/" + encodeURIComponent(driveId), {alt:"media"}, signal);
        const blob = await response.blob();
        if (!blob.type.startsWith("image/") && blob.type !== "application/octet-stream") throw new Error("사진 파일을 읽지 못했습니다.");
        return blob;
      } : undefined,
    };
  });
}
