import { UnstyledButton } from "@mantine/core";
import { IconArrowsMaximize, IconChevronLeft, IconChevronRight, IconZoomIn, IconZoomOut, IconX } from "@tabler/icons-react";
import { useEffect, useRef, useState, type ReactNode } from "react";

type ViewerProps = {
  image: ReactNode;
  title: string;
  position: number;
  total: number;
  onStep: (offset: number) => void;
};

export function PhotoViewer({image,title,position,total,onStep}:ViewerProps){
  const modal = useRef<HTMLDialogElement>(null);
  const viewport = useRef<HTMLDivElement>(null);
  const [expanded,setExpanded] = useState(false);
  const [zoom,setZoom] = useState(false);
  useEffect(()=>{
    setZoom(false);
    viewport.current?.scrollTo(0,0);
  },[position,expanded]);
  function step(offset:number){
    if(position+offset>=0 && position+offset<total) onStep(offset);
  }
  return <>
    <UnstyledButton className="readerImage" aria-label="사진 크게 보기" aria-haspopup="dialog"
      onClick={()=>{setExpanded(true);modal.current?.showModal()}}>
      {!expanded && image}<span><IconArrowsMaximize size={17}/>크게 보기</span>
    </UnstyledButton>
    <dialog className="photoViewer" ref={modal} aria-label="사진 크게 보기" onClose={()=>setExpanded(false)}
      onKeyDown={e=>{
        if(zoom)return;
        if(e.key==="ArrowLeft")step(-1);
        if(e.key==="ArrowRight")step(1);
      }}>
      <div className="viewerHead">
        <strong>{title}</strong>
        <UnstyledButton aria-label="사진 닫기" onClick={()=>modal.current?.close()}><IconX/></UnstyledButton>
      </div>
      <div ref={viewport} className="viewerCanvas" data-zoom={zoom}>
        {expanded && image}
      </div>
      <div className="viewerActions">
        <UnstyledButton aria-label="이전 사진" disabled={position<=0} onClick={()=>step(-1)}><IconChevronLeft/></UnstyledButton>
        <span role="status">{position+1} / {total}</span>
        <UnstyledButton aria-label="다음 사진" disabled={position<0 || position+1>=total} onClick={()=>step(1)}><IconChevronRight/></UnstyledButton>
        <UnstyledButton aria-label={zoom?"사진 축소":"사진 확대"} onClick={()=>setZoom(!zoom)}>{zoom?<IconZoomOut/>:<IconZoomIn/>}</UnstyledButton>
      </div>
    </dialog>
  </>;
}
