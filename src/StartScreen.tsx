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
        <h1 id="start-title">오늘의 현장을<br/>사진으로 남겨요</h1>
        <p>작업 내용을 적고 사진을 한 번에 추가하세요.</p>
      </div>
      <div className="folderArt" aria-hidden="true">
        <div className="folderBack"/>
        <img src="./preview-2.jpg" alt=""/>
        <img src="./preview-site.jpg" alt=""/>
        <div className="folderFront"><Icon name="gallery"/></div>
        <span><Icon name="check"/></span>
      </div>
      <Button className="action primary" leftSection={<Icon name="camera"/>} disabled={disabled} onClick={onCreate}>기록 작성</Button>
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
