import { useEffect, useState } from "react";
import { authorizeDrive, latestDriveBackup, loadIdentity } from "./siteboardDrive";

const webClientId = "618431340218-qmidkfo7t30333l772s67grjmtfdan5l.apps.googleusercontent.com";
export type DriveImportResult = Awaited<ReturnType<typeof latestDriveBackup>>;

export function DriveImport({ onOpen, onBusy }: {
  onOpen: (result: DriveImportResult) => void;
  onBusy: (busy: boolean) => void;
}) {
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
    onBusy(true);
    try {
      if (!ready) {
        await loadIdentity();
        setReady(true);
        setMessage("Google Drive 연결을 눌러 계정을 선택하세요.");
      } else {
        const token = await authorizeDrive(webClientId);
        onOpen(await latestDriveBackup(token));
      }
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "Google Drive에 연결하지 못했습니다.");
    } finally {
      setLoading(false);
      onBusy(false);
    }
  }
  return <>
    <button type="button" className="action primary" disabled={loading || preparing} onClick={open}>
      {preparing ? "Google 로그인 준비 중…" : loading ? "Google Drive 연결 중…" : "Google Drive 연결"}
    </button>
    {message && <small className="driveMessage" role="status">{message}</small>}
  </>;
}
