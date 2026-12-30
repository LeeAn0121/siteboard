import { Button, Paper } from "@mantine/core";
import { Icon } from "./icons";
import { useEffect, useState } from "react";
import {
  activeDriveAccess, authorizeDrive, forgetDriveAccount, latestDriveBackup,
  loadIdentity, rememberDriveAccess, rememberedDriveAccount,
} from "./siteboardDrive";

export type DriveImportResult = Awaited<ReturnType<typeof latestDriveBackup>>;

export function DriveImport({ onOpen, onForget }: {
  onOpen: (result: DriveImportResult) => void;
  onForget: () => void;
}) {
  const [account, setAccount] = useState(rememberedDriveAccount);
  const [ready, setReady] = useState(false);
  const [preparing, setPreparing] = useState(true);
  const [loading, setLoading] = useState(false);
  const [message, setMessage] = useState("");
  useEffect(() => {
    let mounted = true;
    void loadIdentity().then(() => { if (mounted) setReady(true); })
      .catch(error => { if (mounted) setMessage(error.message); })
      .finally(() => { if (mounted) setPreparing(false); });
    return () => { mounted = false; };
  }, []);

  async function open() {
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
        if (confirmed) setAccount(confirmed);
      }
      onOpen(await latestDriveBackup(access.token));
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "Google Drive에 연결하지 못했습니다.");
    } finally {
      setLoading(false);
    }
  }

  return <section className="settingsGroup">
    <h2>계정 연결 상태</h2>
    <Paper className="list driveSettings"><Icon name="cloud"/>
      <p>{account ? `${account} · 기억된 계정` : "사이트보드 앱에서 백업한 Google 계정으로 연결하세요."}</p>
      <div className="csvActions">
        <Button type="button" className="action primary" disabled={loading || (preparing && !activeDriveAccess())} onClick={open}>
          {loading ? "백업을 불러오는 중…" : account || activeDriveAccess() ? "백업 다시 불러오기" : "Google Drive 연결"}
        </Button>
        {(account || activeDriveAccess()) && <Button type="button" className="action" disabled={loading} onClick={() => {
          forgetDriveAccount();
          setAccount("");
          setMessage("");
          onForget();
        }}>연결 해제</Button>}
      </div>
      {message && <small role="status">{message}</small>}
    </Paper>
  </section>;
}
