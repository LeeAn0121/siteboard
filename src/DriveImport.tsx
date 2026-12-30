import { Button, Paper } from "@mantine/core";
import { Icon } from "./icons";
import { useEffect, useState } from "react";
import {
  activeDriveAccess, authorizeDrive, forgetDriveAccount, latestDriveBackup,
  listDriveBackups, type DriveFile, loadIdentity, rememberDriveAccess, rememberedDriveAccount,
} from "./siteboardDrive";

export type DriveImportResult = Awaited<ReturnType<typeof latestDriveBackup>>;

export function DriveImport({ onOpen, onForget }: {
  onOpen: (result: DriveImportResult, selectedId?: string) => void;
  onForget: () => void;
}) {
  const [account, setAccount] = useState(rememberedDriveAccount);
  const [connected, setConnected] = useState(() => !!activeDriveAccess());
  const [ready, setReady] = useState(false);
  const [preparing, setPreparing] = useState(true);
  const [loading, setLoading] = useState(false);
  const [files, setFiles] = useState<DriveFile[]>([]);
  const [message, setMessage] = useState("");
  useEffect(() => {
    let mounted = true;
    void loadIdentity().then(() => { if (mounted) setReady(true); })
      .catch(error => { if (mounted) setMessage(error.message); })
      .finally(() => { if (mounted) setPreparing(false); });
    return () => { mounted = false; };
  }, []);

  async function open(selected?: DriveFile) {
    let selectedId = selected?.id;
    setMessage("");
    setLoading(true);
    try {
      let access = activeDriveAccess();
      if (!access) {
        if (!ready) {
          await loadIdentity();
          setReady(true);
          setMessage("Google Drive 버튼을 눌러 계속하세요.");
          return;
        }
        access = await authorizeDrive(account);
        const confirmed = await rememberDriveAccess(access);
        if (confirmed && account && confirmed !== account) {
          setFiles([]);
          onForget();
          selected = undefined;
          selectedId = undefined;
        }
        if (confirmed) setAccount(confirmed);
      }
      if (!selected) {
        const available = await listDriveBackups(access.token);
        setFiles(available);
        selected = available[0];
      }
      onOpen(await latestDriveBackup(access.token, undefined, selected), selectedId);
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "Google Drive에 연결하지 못했습니다.");
    } finally {
      setConnected(!!activeDriveAccess());
      setLoading(false);
    }
  }

  return <section className="settingsGroup">
    <h2>계정 연결 상태</h2>
    <Paper className="list driveSettings"><Icon name="cloud"/>
      <p>{account || "사이트보드 앱에서 백업한 Google 계정으로 연결하세요."}</p>
      <small>{connected ? "연결됨 · 이 탭에서 최신 백업을 볼 수 있어요." : account ? "기억한 계정으로 다시 연결할 수 있어요." : "사진과 설정의 자동 백업은 Android 앱에서 관리하세요."}</small>
      <div className="csvActions">
        <Button type="button" className="action primary" disabled={loading || (preparing && !activeDriveAccess())} onClick={() => open()}>
          {loading ? "백업을 불러오는 중…" : connected ? "백업 다시 불러오기" : account ? "기존 계정으로 이어가기" : "Google Drive 연결"}
        </Button>
        {(account || activeDriveAccess()) && <Button type="button" className="action" disabled={loading} onClick={() => {
          forgetDriveAccount();
          setFiles([]);
          setConnected(false);
          setAccount("");
          setMessage("");
          onForget();
        }}>연결 해제</Button>}
      </div>
      {message && <small role="status">{message}</small>}
      {message && connected && files.length > 1 && <details open>
        <summary>다른 날짜의 백업 열기</summary>
        {files.map(file => <button className="link" key={file.id} disabled={loading} onClick={() => open(file)}>
          {file.createdTime ? new Date(file.createdTime).toLocaleString("ko-KR") : file.name}
        </button>)}
      </details>}
    </Paper>
  </section>;
}
