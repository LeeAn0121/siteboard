const scope = "https://www.googleapis.com/auth/drive.file";
const driveEndpoint = "https://www.googleapis.com/drive/v3/files";

type TokenClient = { requestAccessToken(options?: {prompt: string}): void };
type Identity = {
  initTokenClient(config: {
    client_id: string;
    scope: string;
    include_granted_scopes: boolean;
    callback: (result: {access_token?: string; scope?: string; error?: string}) => void;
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

export function authorizeDrive(id: string) {
  return new Promise<string>((resolve, reject) => {
    const sdk = identity();
    if (!sdk) { reject(new Error("Google 로그인을 준비하는 중입니다.")); return; }
    sdk.initTokenClient({
      client_id:id, scope, include_granted_scopes:false,
      callback: result => {
        if (result.access_token && result.scope?.split(" ").includes(scope)) resolve(result.access_token);
        else reject(new Error("Google Drive 접근에 동의해야 백업을 읽을 수 있습니다."));
      },
      error_callback: error => reject(new Error(error.type === "popup_closed"
        ? "Google 로그인 창을 닫았습니다." : "Google 로그인 창을 열지 못했습니다. 팝업 차단 설정을 확인해 주세요.")),
    }).requestAccessToken({prompt:"select_account"});
  });
}

async function requestDrive(token: string, path: string, params: Record<string, string>, signal?: AbortSignal) {
  const url = driveEndpoint + path + "?" + new URLSearchParams(params);
  const response = await fetch(url, {headers:{Authorization:`Bearer ${token}`}, cache:"no-store", signal});
  if (response.status === 401) throw new Error("Google 연결이 만료되었습니다. 다시 로그인해 주세요.");
  if (response.status === 403) throw new Error("백업에 접근할 수 없습니다. 앱과 같은 Google 계정 및 Cloud 프로젝트인지 확인해 주세요.");
  if (!response.ok) throw new Error("Google Drive 백업을 읽지 못했습니다. 잠시 후 다시 시도해 주세요.");
  return response;
}

type DriveFile = { id: string; name: string; createdTime?: string };
export async function latestDriveBackup(token: string, signal?: AbortSignal) {
  let pageToken = "";
  do {
    const list = await requestDrive(token, "", {
      q:"trashed = false and name contains 'siteboard_sites_'", orderBy:"createdTime desc",
      fields:"nextPageToken,files(id,name,createdTime)", pageSize:"100", spaces:"drive",
      ...(pageToken ? {pageToken} : {}),
    }, signal);
    const result = await list.json() as {files?: DriveFile[]; nextPageToken?: string};
    const backup = result.files?.find(file => /^siteboard_sites_.+\.json$/.test(file.name));
    if (backup) {
      const response = await requestDrive(token, "/" + encodeURIComponent(backup.id), {alt:"media"}, signal);
      return {backup, records:readDriveRecords(await response.json(), token)};
    }
    pageToken = result.nextPageToken ?? "";
  } while (pageToken);
  throw new Error("이 계정에 접근 가능한 현장 기록 백업이 없습니다. 같은 계정으로 앱에서 Google Drive 백업을 실행한 뒤 다시 연결해 주세요.");
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

export function readDriveRecords(value: unknown, token: string) {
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
      ["위치",location],["메모",text("memo")], ...custom.map(([label,val]): [string,string] =>
        [label.startsWith("custom_") ? "추가 입력" : label,val]),
    ];
    return {
      id:index + 1, site, caption:description || site, description, location, date:row.date,
      fields:custom.map(([, val]) => val),
      csvDetails:details.filter(([, val]) => val.trim()),
      loadPhoto:driveId ? async (signal: AbortSignal) => {
        const response = await requestDrive(token, "/" + encodeURIComponent(driveId), {alt:"media"}, signal);
        const blob = await response.blob();
        if (!blob.type.startsWith("image/") && blob.type !== "application/octet-stream") throw new Error("사진 파일을 읽지 못했습니다.");
        return blob;
      } : undefined,
    };
  });
}
