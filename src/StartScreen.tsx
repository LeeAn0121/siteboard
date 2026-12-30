import { Button, Paper, UnstyledButton } from "@mantine/core";
import type { ChangeEventHandler } from "react";
import { Icon } from "./icons";

type StartProps = {
  disabled: boolean;
  onCreate: () => void;
  onExample: () => void;
  onFile: ChangeEventHandler<HTMLInputElement>;
};

export function StartScreen({disabled, onCreate, onExample, onFile}: StartProps) {
  return <section className="welcome" aria-labelledby="start-title">
    <Paper className="startHero">
      <div className="heroCopy">
        <h1 id="start-title">현장 사진을<br/>기록으로 남기세요</h1>
        <p>작업 내용을 한 번 입력하고<br/>사진을 여러 장 등록할 수 있어요.</p>
      </div>
      <div className="firstPhotos" aria-hidden="true">
        <img src="./preview-site.jpg" alt=""/><img src="./preview-2.jpg" alt=""/>
      </div>
      <Button className="action primary" leftSection={<Icon name="camera"/>} disabled={disabled} onClick={onCreate}>새 기록 작성</Button>
    </Paper>
    <div className="startSources">
      <h2>기존 기록 불러오기</h2>
      <UnstyledButton component="a" href="#drive">
        <Icon name="cloud"/><span><b>Google Drive</b><small>앱에서 백업한 사진과 기록</small></span><Icon name="right"/>
      </UnstyledButton>
      <Paper component="label" className="openCsv">
        <Icon name="csv"/><span><b>CSV 파일</b><small>현장별 기록 불러오기</small></span><Icon name="right"/>
        <input aria-label="기록 CSV 파일 열기" type="file" accept=".csv,text/csv" onChange={onFile}/>
      </Paper>
    </div>
    <UnstyledButton className="link tryExample" onClick={onExample}>
      <span aria-hidden="true">{[3,4,5].map(id=><img key={id} src={"./preview-"+id+".jpg"} alt=""/>)}</span>
      예시 현장 둘러보기 <Icon name="right"/>
    </UnstyledButton>
  </section>;
}
