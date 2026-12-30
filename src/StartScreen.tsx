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
      <div className="firstPhotos" aria-hidden="true">
        <img src="./preview-site.jpg" alt=""/><img src="./preview-2.jpg" alt=""/><img src="./preview-4.jpg" alt=""/>
      </div>
      <div className="heroCopy">
        <h1 id="start-title">첫 현장 기록을 남겨보세요</h1>
        <p>작업 내용을 적고 사진을 여러 장 선택하면<br/>사진마다 기록이 만들어져요.</p>
      </div>
      <Button className="action primary" leftSection={<Icon name="camera"/>} disabled={disabled} onClick={onCreate}>새 기록 작성</Button>
    </Paper>
    <div className="startSources">
      <h2>내 기록 열기</h2>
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
