import { Button, TextInput, Textarea, UnstyledButton } from "@mantine/core";
import {useEffect, useMemo, useRef, useState} from "react";
import {Icon} from "./icons";
import type {Post} from "./index";

type Entry = {id:number; site:string; description:string; location:string; memo:string; date:string; updated:string; filename:string};
const database = () => new Promise<IDBDatabase>((resolve,reject)=>{
  const request=indexedDB.open("siteboard.records",1);
  request.onupgradeneeded=()=>{
    request.result.createObjectStore("entries",{keyPath:"id",autoIncrement:true});
    request.result.createObjectStore("photos");
  };
  request.onsuccess=()=>resolve(request.result);
  request.onerror=()=>reject(request.error);
});
async function transaction<T>(mode:IDBTransactionMode,run:(entries:IDBObjectStore,photos:IDBObjectStore)=>IDBRequest<T>|void) {
  const db=await database();
  try {
    return await new Promise<T>((resolve,reject)=>{
      const tx=db.transaction(["entries","photos"],mode);
      tx.onabort=()=>reject(tx.error);
      try {
        const result=run(tx.objectStore("entries"), tx.objectStore("photos"));
        tx.oncomplete=()=>resolve(result?.result as T);
      } catch(error) { tx.abort();reject(error); }
    });
  } finally { db.close() }
}
function asPost(row:Entry):Post {
  const {id,site,location,date,description,memo,filename,updated}=row;
  return {id,site,location,date,description,memo,caption:description||location||site,
    csvDetails:([["등록일",date],["마지막 수정일",updated],["작업 내용",description],["상세 위치",location],["메모",memo],["원본파일명",filename]] as [string,string][]).filter(([,value])=>value),
    loadPhoto:async signal=>{
      signal.throwIfAborted();
      const blob=await transaction<Blob>("readonly",(_,photos)=>photos.get(id));
      signal.throwIfAborted();
      if(!blob) throw Error();
      return blob;
    }
  };
}
function stamp(){
  const now=new Date();
  return new Date(+now-now.getTimezoneOffset()*60000).toISOString().slice(0,19).replace("T"," ");
}
async function verifyPhoto(file:File){
  const url=URL.createObjectURL(file);
  try {
    const image=new Image();
    image.src=url;
    await image.decode();
  } finally {URL.revokeObjectURL(url)}
}
function Thumbnail({file}:{file:File}) {
  const [src,setSrc]=useState<string>();
  useEffect(()=>{
    const url=URL.createObjectURL(file);setSrc(url);return ()=>URL.revokeObjectURL(url);
  },[file]);
  return <img src={src} alt={file.name} />;
}
export function useDeviceRecords(){
  const [entries,setEntries]=useState<Entry[]>([]);
  const [error,setError]=useState("");
  const [ready,setReady]=useState(false);
  const [editor,setEditor]=useState<{site:string;entry?:Entry}>();
  const [busy,setBusy]=useState(false);
  const [files,setFiles]=useState<File[]>([]);
  const [warning,setWarning]=useState("");
  const [confirm,setConfirm]=useState<"delete"|"discard">();
  const dialog=useRef<HTMLDialogElement>(null);
  const dirty=useRef(false);
  const sequence=useRef(0);
  async function refresh(){
    const token=++sequence.current;
    try {
      const rows=await transaction<Entry[]>("readonly",entries=>entries.getAll());
      if(token===sequence.current){
        setEntries(rows.sort((a,b)=>b.date.localeCompare(a.date)||b.id-a.id));
        setError("");
      }
    }catch{setError("브라우저 저장소를 열 수 없습니다. 사이트 데이터 설정을 확인하세요.")}
    finally{if(token===sequence.current)setReady(true)}
  }
  useEffect(()=>{
    void refresh();
    window.addEventListener("focus",refresh);
    return ()=>window.removeEventListener("focus",refresh);
  },[]);
  useEffect(()=>{
    if(!editor)return;
    dialog.current?.showModal();
    const prevent=(event:BeforeUnloadEvent)=>{if(dirty.current){event.preventDefault();event.returnValue=true}};
    addEventListener("beforeunload",prevent);
    return ()=>removeEventListener("beforeunload",prevent);
  },[editor]);
  function open(site:string,id?:number){
    setWarning("");setConfirm(undefined);setFiles([]);dirty.current=false;
    setEditor({site,entry:entries.find(row=>row.id===id)});
  }
  function close(){
    dialog.current?.close();setEditor(undefined);setFiles([]);dirty.current=false;
  }
  function cancel(){
    if(busy)return;
    if(dirty.current && confirm!=="discard")setConfirm("discard");
    else close();
  }
  const old=editor?.entry;
  async function save(form:HTMLFormElement,onDone:(site:string)=>void){
    const values=new FormData(form);
    const field=(name:string)=>String(values.get(name)||"").trim();
    const site=field("site");
    if(confirm||busy)return;
    if(!site){setWarning("현장명을 입력하세요.");return}
    if(!old&&!files.length){setWarning("사진을 한 장 이상 선택하세요.");return}
    const info={site,description:field("description"),location:field("location"),memo:field("memo")};
    setBusy(true);setWarning("");
    try {
      for(const file of files) {
        try {await verifyPhoto(file)}
        catch {setWarning(file.name+" 파일을 읽지 못했습니다. 사진을 다시 선택하세요.");return}
      }
      const now=stamp();
      await transaction("readwrite",(entries,photos)=>{
        if(old) {
          const current=entries.get(old.id);
          current.onsuccess=()=>{
            if(!current.result||current.result.updated!==old.updated){entries.transaction.abort();return}
            entries.put({...old,...info,updated:now,filename:files[0]?.name||old.filename});
            if(files.length)photos.put(files[0],old.id);
          };
        }else for(const file of files){
          const id=entries.add({...info,date:now,updated:"",filename:file.name});
          id.onsuccess=()=>photos.add(file,id.result);
        }
      });
      await refresh();close();onDone(site);
    }catch{setWarning("저장하지 못했습니다. 남은 용량과 다른 탭에서 변경한 기록을 확인하세요.")}
    finally{setBusy(false)}
  }
  async function remove(id:number,done:()=>void){
    setBusy(true);
    try {
      await transaction("readwrite",(entries,photos)=>{
        const current=entries.get(id);
        current.onsuccess=()=>{
          if(!current.result||current.result.updated!==old?.updated){entries.transaction.abort();return}
          entries.delete(id);photos.delete(id);
        };
      });
      await refresh();close();done();
    }catch{setWarning("삭제하지 못했습니다. 다시 시도하세요.")}
    finally{setBusy(false)}
  }
  function render(onDone:(site:string)=>void){
    return editor && <dialog className="deviceEditor" ref={dialog} aria-labelledby="device-title" onCancel={e=>{e.preventDefault();cancel()}}>
      <form onInput={()=>{dirty.current=true;setConfirm(undefined)}} onSubmit={e=>{e.preventDefault();if(!busy&&!confirm)void save(e.currentTarget,onDone)}}>
        <div className="editorTop"><h2 id="device-title">{old?"기록 수정":"기록 작성"}</h2><UnstyledButton type="button" aria-label="닫기" onClick={cancel}><Icon name="close"/></UnstyledButton></div>
        <fieldset disabled={busy}>
          <h3><span>1</span> 현장과 작업 정보</h3>
          <TextInput label="현장명" name="site" required maxLength={200} defaultValue={editor.site} placeholder="현장명 입력" list="known-sites" leftSection={<Icon name="sites"/>}/>
          <datalist id="known-sites">{[...new Set(entries.map(e=>e.site))].map(name=><option key={name} value={name}/>)}</datalist>
          <TextInput label="작업 내용" name="description" defaultValue={old?.description} placeholder="예: 외벽 마감 확인" leftSection={<Icon name="records"/>}/>
          <TextInput label="상세 위치" name="location" defaultValue={old?.location} placeholder="예: 101동 3층" leftSection={<Icon name="location"/>}/>
          <Textarea label="메모" name="memo" placeholder="특이사항을 적어주세요" autosize minRows={2} maxRows={6} defaultValue={old?.memo}/>
          <h3><span>2</span> {old?"사진 교체":"현장 사진"} {files.length>0&&files.length+"장"}</h3>
          <div className="photoInputs">{[true,false].map(camera=><label key={String(camera)}>
            <Icon name={camera?"camera":"gallery"}/>{camera?"사진 촬영":old?"사진 선택":"여러 장 선택"}
            <input type="file" accept="image/*" capture={camera?"environment":undefined} multiple={!camera&&!old} onChange={e=>{
              const selected=Array.from(e.target.files||[]);
              if(selected.length){setFiles(prev=>old?selected.slice(0,1):[...prev,...selected]);setWarning("")}
              e.target.value="";
            }}/>
          </label>)}</div>
          {!!files.length&&<div className="photoQueue">{files.map((file,i)=><button key={i} type="button" aria-label={file.name+" 선택 취소"} onClick={()=>setFiles(prev=>prev.filter((_,n)=>n!==i))}><Thumbnail file={file}/><Icon name="close"/></button>)}</div>}
          {old&&!files.length&&<small>기존 사진 유지 · {old.filename}</small>}
          <small className="storageHint"><Icon name="device"/>이 브라우저에만 저장됩니다. 사이트 데이터 삭제 시 기록도 사라집니다.</small>
          {old&&<Button className="deleteEntry" variant="subtle" leftSection={<Icon name="delete"/>} type="button" onClick={()=>setConfirm("delete")}>기록 삭제</Button>}
        </fieldset>
        <footer>
          {warning&&<p role="alert">{warning}</p>}
          {confirm ? <><p role="alert">{confirm==="delete"?"이 기록과 저장된 사진을 영구 삭제할까요?":"작성 중인 내용을 버릴까요?"}</p>
            <div className="row"><button type="button" disabled={busy} onClick={()=>setConfirm(undefined)}>취소</button>
              <button className="deleteEntry" type="button" disabled={busy} onClick={()=>confirm==="delete"&&old?void remove(old.id,()=>onDone("")):close()}>{confirm==="delete"?"영구 삭제":"버리기"}</button></div></> :
            <Button className="action primary" leftSection={<Icon name="check"/>} disabled={busy} type="submit">{busy?"저장 중…":old?"수정 완료":files.length>1?files.length+"건 저장":"기록 저장"}</Button>}
        </footer>
      </form>
    </dialog>
  }
  const posts=useMemo(()=>entries.map(asPost),[entries]);
  return {posts,error,ready,open,render};
}
