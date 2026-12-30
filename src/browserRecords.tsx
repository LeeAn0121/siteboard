import type {Patch} from "./studio/media";
import { Button, TextInput, Textarea, UnstyledButton } from "@mantine/core";
import {useEffect, useMemo, useRef, useState} from "react";
import {Icon} from "./icons";
import type {Post} from "./index";

type Entry = {group?:string;phase?:string;id:number; trashed?:string; revision?:number; site:string; description:string; location:string; memo:string; date:string; updated:string; filename:string};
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
function asPost(row:Entry):Post & Patch {
  const {id,site,location,date,description,memo,filename,updated}=row;
  return {id,site,location,date,description,memo,group:row.group,phase:row.phase,fields:[row.group||"",row.phase||""],caption:description||location||site,
    csvDetails:([["등록일",date],["마지막 수정일",updated],["작업 내용",description],["상세 위치",location],["메모",memo],["작업 그룹",row.group||""],["작업 단계",row.phase||""],["원본파일명",filename]] as [string,string][]).filter(([,value])=>value),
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
function PhotoQueue({files,remove}:{files:File[];remove:(index:number)=>void}){
  const dialog=useRef<HTMLDialogElement>(null);
  const [selected,select]=useState<number>();
  const [zoom,setZoom]=useState(false);
  const focus=useRef<HTMLDivElement>(null);
  const gesture=useRef<{x:number;y:number}|null>(null);
  function move(index:number){
    if(!files[index])return;
    select(index);
    setZoom(false);
    focus.current?.scrollTo(0,0);
  }
  return <>
    <div className="photoQueue" role="group" aria-label="선택한 사진">
      {files.map((file,i)=><div key={i}>
        <button type="button" aria-label={i+1+"번째 사진 확인"} onClick={()=>{move(i);dialog.current?.showModal()}}>
          <Thumbnail file={file}/><span>{i+1}</span>
        </button>
        <button className="removePhoto" type="button" aria-label={file.name+" 선택 취소"} onClick={()=>remove(i)}>선택 해제</button>
      </div>)}
    </div>
    <dialog className="queuePreview" ref={dialog} aria-label="저장 전 사진 확인" onClose={()=>select(undefined)}
      onKeyDown={e=>{
        if(selected===undefined || zoom)return;
        if(e.key==="ArrowLeft")move(selected-1);
        if(e.key==="ArrowRight")move(selected+1);
      }}>
      {selected!==undefined && files[selected] && <>
        <div className="row"><b role="status">{selected+1} / {files.length}</b>
          <button type="button" onClick={()=>dialog.current?.close()}>닫기</button></div>
        <div ref={focus} className="previewCanvas" data-zoom={zoom}
          onTouchStart={e=>{const p=e.touches[0];gesture.current=e.touches.length===1?{x:p.clientX,y:p.clientY}:null}}
          onTouchEnd={e=>{
            const start=gesture.current;gesture.current=null;
            if(zoom || !start || e.touches.length)return;
            const end=e.changedTouches[0],dx=end.clientX-start.x;
            if(Math.abs(dx)>50 && Math.abs(dx)>Math.abs(end.clientY-start.y)*1.5)move(selected+(dx>0?-1:1));
          }}><Thumbnail file={files[selected]}/></div>
        <div className="row">
          <button type="button" disabled={!selected} aria-label="이전 사진" onClick={()=>move(selected-1)}><Icon name="back"/></button>
          <button type="button" onClick={()=>setZoom(!zoom)}>{zoom?"원래 크기":"확대"}</button>
          <button type="button" disabled={selected===files.length-1} aria-label="다음 사진" onClick={()=>move(selected+1)}><Icon name="right"/></button>
        </div>
      </>}
    </dialog>
  </>;
}
export function useDeviceRecords(){
  const [entries,setEntries]=useState<Entry[]>([]);
  const [error,setError]=useState("");
  const [notice,setNotice]=useState("");
  const [purge,setPurge]=useState<Entry>();
  const [trashQuery,setTrashQuery]=useState("");
  const purgeDialog=useRef<HTMLDialogElement>(null);
  useEffect(()=>{if(purge)purgeDialog.current?.showModal()},[purge]);
  const [ready,setReady]=useState(false);
  const [editor,setEditor]=useState<{site:string;entry?:Entry;copy?:Entry}>();
  const [rename,setRename]=useState<{site:string;rows:Entry[]}>();
  const renameDialog=useRef<HTMLDialogElement>(null);
  useEffect(()=>{if(rename)renameDialog.current?.showModal()},[rename]);
  const [busy,setBusy]=useState(false);
  const [files,setFiles]=useState<File[]>([]);
  const [warning,setWarning]=useState("");
  const [confirm,setConfirm]=useState<"delete"|"discard">();
  const dialog=useRef<HTMLDialogElement>(null);
  const dirty=useRef(false);
  const [draft,setDraft]=useState<Record<string,string>>()
  const [hint,setHint]=useState("")
  const draftId=(site:string)=>"siteboard.draft."+site
  function remember(form:HTMLFormElement){
    if(!editor||editor.entry||editor.copy)return
    const values=new FormData(form)
    try{
      sessionStorage.setItem(draftId(editor.site),JSON.stringify(Object.fromEntries(["site","description","location","memo"].map(k=>[k,values.get(k)]))))
      setHint("이 탭에 입력 내용을 임시 저장했습니다. 사진은 다시 선택하세요.")
    }catch{setHint("임시저장을 사용할 수 없습니다.")}
  }
  function forget(){
    if(editor&&!editor.entry&&!editor.copy)try{sessionStorage.removeItem(draftId(editor.site))}catch{}
  }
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
  function editSite(site:string) {
    setWarning("");
    setRename({site,rows:entries.filter(row=>row.site===site)});
  }
  async function renameSite(name:string,onDone:(site:string)=>void){
    if(!rename||busy)return;
    const next=name.trim();
    if(!next||next===rename.site){setWarning("새 현장명을 입력하세요.");return}
    let conflict="";
    setBusy(true);
    try{
      const expected=new Map(rename.rows.map(row=>[row.id,row.revision]));
      await transaction("readwrite",store=>{
        const request=store.getAll();
        request.onsuccess=()=>{
          const rows:Entry[]=request.result;
          const affected=rows.filter(row=>row.site===rename.site);
          if(rows.some(row=>row.site!==rename.site && row.site.normalize()===next.normalize())){
            conflict="기록 또는 휴지통에 같은 현장명이 있습니다.";
          }else if(affected.length!==expected.size || affected.some(row=>!expected.has(row.id)||expected.get(row.id)!==row.revision)){
            conflict="다른 창에서 기록이 변경됐습니다. 목록에서 다시 시도하세요.";
          }
          if(conflict){store.transaction.abort();return}
          const updated=stamp();
          for(const row of affected)store.put({...row,site:next,updated,revision:(row.revision??0)+1});
        };
      });
      await refresh();
      setRename(undefined);
      onDone(next);
    }catch{setWarning(conflict||"현장명을 변경하지 못했습니다. 다시 시도하세요.")}
    finally{setBusy(false)}
  }
  function open(site:string,id?:number,copy=false){
    setWarning("");setConfirm(undefined);setFiles([]);dirty.current=false;
    const row=entries.find(item=>!item.trashed && item.id===id);
    if(id!==undefined && !row)return;
    setDraft(undefined);setHint("")
    if(!row)try{
      const saved=JSON.parse(sessionStorage.getItem(draftId(site))||"null")
      const template=JSON.parse(localStorage.getItem("siteboard.template."+site)||"null")
      if(saved||template){setDraft(saved||template);setHint(saved?"임시저장한 내용을 복원했습니다.":"현장 기본 양식을 적용했습니다.")}
    }catch{}
    setEditor({site,entry:copy?undefined:row,copy:copy?row:undefined});
  }
  function close(){
    dialog.current?.close();setEditor(undefined);setFiles([]);dirty.current=false;
  }
  function cancel(){
    if(busy)return;
    if(confirm)setConfirm(undefined);
    else if(dirty.current)setConfirm("discard");
    else close();
  }
  const old=editor?.entry;
  const initial=old??editor?.copy??draft;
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
            if(!current.result||current.result.trashed||current.result.revision!==old.revision||current.result.updated!==old.updated){entries.transaction.abort();return}
            entries.put({...old,...info,revision:(old.revision??0)+1,updated:now,filename:files[0]?.name||old.filename});
            if(files.length)photos.put(files[0],old.id);
          };
        }else for(const file of files){
          const id=entries.add({...info,date:now,updated:"",filename:file.name});
          id.onsuccess=()=>photos.add(file,id.result);
        }
      });
      await refresh();forget();close();onDone(site);
    }catch{setWarning("저장하지 못했습니다. 남은 용량과 다른 탭에서 변경한 기록을 확인하세요.")}
    finally{setBusy(false)}
  }
  async function remove(id:number,done:()=>void){
    setBusy(true);
    try {
      await transaction("readwrite",entries=>{
        const current=entries.get(id);
        current.onsuccess=()=>{
          if(!current.result||current.result.trashed||current.result.revision!==old?.revision||current.result.updated!==old?.updated){entries.transaction.abort();return}
          entries.put({...current.result,trashed:stamp(),revision:(current.result.revision??0)+1});
        };
      });
      await refresh();close();done();
    }catch{setWarning("삭제하지 못했습니다. 다시 시도하세요.")}
    finally{setBusy(false)}
  }
  async function changeTrash(row:Entry,erase=false){
    if(busy || !row.trashed)return;
    setBusy(true);
    try{
      await transaction("readwrite",(entries,photos)=>{
        const request=entries.get(row.id);
        request.onsuccess=()=>{
          const current:Entry|undefined=request.result;
          if(!current || current.trashed!==row.trashed || current.revision!==row.revision){
            entries.transaction.abort();return;
          }
          if(erase){entries.delete(row.id);photos.delete(row.id)}
          else entries.put({...current,trashed:undefined,revision:(current.revision??0)+1});
        };
      });
      setNotice(erase?"기록과 사진을 영구 삭제했습니다.":row.site+"에 기록을 복구했습니다.");
    }catch{setNotice("처리하지 못했습니다. 다른 탭에서 변경한 기록을 확인하세요.")}
    finally{setPurge(undefined);await refresh();setBusy(false)}
  }
  const trash=useMemo(()=>entries.filter(row=>row.trashed).sort((a,b)=>b.trashed!.localeCompare(a.trashed!)),[entries]);
  function trashPage(){
    const results=trash.filter(row=>trashQuery.trim().toLowerCase().split(/\s+/).every(word=>
      [row.site,row.description,row.location,row.date,row.trashed].join(" ").toLowerCase().includes(word)));
    return <section className="localTrash">
      <p>이 브라우저에서 삭제한 사진과 기록입니다. 영구 삭제 전까지 기기 저장 공간을 사용합니다.</p>
      {!!trash.length && <TextInput type="search" size="md" leftSection={<Icon name="search"/>} aria-label="휴지통 검색" placeholder="현장, 작업, 위치, 날짜 검색" value={trashQuery} onChange={e=>setTrashQuery(e.currentTarget.value)}/>}
      {notice && <p role="status">{notice}</p>}
      {!results.length && <p className="empty">{trash.length?"검색 결과가 없습니다.":"휴지통이 비어 있습니다."}</p>}
      {results.map(row=><article key={row.id}>
        <small>{row.site} · {row.date}</small>
        <b>{row.description || row.location || row.filename}</b>
        <small>{row.filename} · {row.trashed?.slice(0,10)} 삭제</small>
        <div><button disabled={busy} onClick={()=>setPurge(row)}>영구 삭제</button>
          <button className="action primary" disabled={busy} onClick={()=>void changeTrash(row)}>복구</button></div>
      </article>)}
      {purge && <dialog className="siteDialog" ref={purgeDialog} aria-labelledby="purge-title" onCancel={()=>setPurge(undefined)}>
        <h2 id="purge-title">기록과 사진을 영구 삭제할까요?</h2>
        <p>{purge.site} · {purge.filename}</p><p>삭제 후에는 복구할 수 없습니다.</p>
        <div className="row"><button disabled={busy} onClick={()=>setPurge(undefined)}>취소</button>
          <button disabled={busy} onClick={()=>void changeTrash(purge,true)}>영구 삭제</button></div>
      </dialog>}
    </section>;
  }
  function render(onDone:(site:string)=>void){
    if(rename) return <dialog className="siteDialog renameSite" ref={renameDialog} aria-labelledby="rename-title"
        onCancel={event=>{event.preventDefault();if(!busy)setRename(undefined)}}>
      <form onSubmit={event=>{event.preventDefault();void renameSite(String(new FormData(event.currentTarget).get("site")||""),onDone)}}>
        <h2 id="rename-title">현장명 변경</h2>
        <p>{rename.site}</p>
        <TextInput required name="site" label="새 현장명" defaultValue={rename.site} maxLength={200} size="md" disabled={busy}/>
        <p>이 브라우저의 기록 {rename.rows.filter(row=>!row.trashed).length}건과 휴지통 {rename.rows.filter(row=>row.trashed).length}건에 함께 적용합니다. 사진은 그대로 유지됩니다.</p>
        {warning && <p role="alert">{warning}</p>}
        <div className="row"><button type="button" disabled={busy} onClick={()=>setRename(undefined)}>취소</button>
          <button className="action primary" type="submit" disabled={busy}>이름 변경</button></div>
      </form>
    </dialog>
    return editor && <dialog className="deviceEditor" ref={dialog} aria-labelledby="device-title" onCancel={e=>{if(e.target===e.currentTarget){e.preventDefault();cancel()}}}>
      <form onInput={e=>{dirty.current=true;setConfirm(undefined);remember(e.currentTarget)}} onSubmit={e=>{e.preventDefault();if(!busy&&!confirm)void save(e.currentTarget,onDone)}}>
        <div className="editorTop"><h2 id="device-title">{old?"기록 수정":editor.copy?"같은 내용으로 새 기록":"기록 작성"}</h2><UnstyledButton type="button" aria-label="닫기" onClick={cancel}><Icon name="close"/></UnstyledButton></div>
        {editor.copy&&<p className="copyHint">작업 내용과 위치, 메모를 가져왔습니다. 새 사진을 선택해 저장하세요.</p>}
        <fieldset disabled={busy}>
          <h3><span>1</span> 현장과 작업 정보</h3>
          <TextInput label="현장명" name="site" required maxLength={200} defaultValue={draft?.site??editor.site} placeholder="현장명 입력" list="known-sites" leftSection={<Icon name="sites"/>}/>
          <datalist id="known-sites">{[...new Set(posts.map(e=>e.site))].map(name=><option key={name} value={name}/>)}</datalist>
          <TextInput label="작업 내용" name="description" list="frequent" defaultValue={initial?.description} placeholder="예: 외벽 마감 확인" leftSection={<Icon name="records"/>}/>
          <datalist id="frequent">{[...new Set(posts.filter(p=>!editor.site||p.site===editor.site).map(p=>p.description).filter(Boolean))].slice(0,20).map(v=><option key={v} value={v}/>)}</datalist>
          <TextInput label="상세 위치" name="location" defaultValue={initial?.location} placeholder="예: 101동 3층" leftSection={<Icon name="location"/>}/>
          <Textarea label="메모" name="memo" placeholder="특이사항을 적어주세요" autosize minRows={2} maxRows={6} defaultValue={initial?.memo}/>
          <div className="quickFields">
          <button type="button" onClick={e=>{
            const form=e.currentTarget.form!,site=String(new FormData(form).get("site")||"").trim()
            const row=posts.find(p=>p.site===site)
            if(!row){setHint("이 현장에 이전 기록이 없습니다.");return}
            for(const key of ["description","location","memo"] as const){
              const field=form.elements.namedItem(key) as HTMLInputElement
              if(!field.value)field.value=row[key]||""
            }
            dirty.current=true;remember(form)
          }}>빈칸에 이전 작업 적용</button>
          <button type="button" onClick={e=>{
            const f=new FormData(e.currentTarget.form!),site=String(f.get("site")||"").trim()
            if(!site){setHint("현장명을 먼저 입력하세요.");return}
            try{localStorage.setItem("siteboard.template."+site,JSON.stringify({site,description:f.get("description"),location:f.get("location"),memo:f.get("memo")}));setHint("현장 기본 양식을 저장했습니다.")}catch{setHint("저장 공간을 확인하세요.")}
          }}>기본 양식 저장</button></div>
          {hint&&<small role="status">{hint}</small>}
          <h3><span>2</span> {old?"사진 교체":"현장 사진"} {files.length>0&&files.length+"장"}</h3>
          <div className="photoInputs">{[true,false].map(camera=><label key={String(camera)}>
            <Icon name={camera?"camera":"gallery"}/>{camera?"사진 촬영":old?"사진 선택":"여러 장 선택"}
            <input type="file" accept="image/*" capture={camera?"environment":undefined} multiple={!camera&&!old} onChange={e=>{
              const selected=Array.from(e.target.files||[]);
              if(selected.length){dirty.current=true;setConfirm(undefined);setFiles(prev=>old?selected.slice(0,1):[...prev,...selected]);setWarning("")}
              e.target.value="";
            }}/>
          </label>)}</div>
          {!!files.length&&<PhotoQueue files={files} remove={i=>{
            dirty.current=true;setConfirm(undefined);setWarning("");
            setFiles(prev=>prev.filter((_,n)=>n!==i));
          }}/>}
          {old&&!files.length&&<small>기존 사진 유지 · {old.filename}</small>}
          <small className="storageHint"><Icon name="device"/>이 브라우저에만 저장됩니다. 사이트 데이터 삭제 시 기록도 사라집니다.</small>
          {old&&<Button className="deleteEntry" variant="subtle" leftSection={<Icon name="delete"/>} type="button" onClick={()=>setConfirm("delete")}>기록 삭제</Button>}
        </fieldset>
        <footer>
          {warning&&<p role="alert">{warning}</p>}
          {confirm ? <><p role="alert">{confirm==="delete"?"사진과 기록을 휴지통으로 옮길까요? 설정에서 복구할 수 있습니다.":"작성 중인 내용을 버릴까요?"}</p>
            <div className="row"><button type="button" disabled={busy} onClick={()=>setConfirm(undefined)}>취소</button>
              <button className="deleteEntry" type="button" disabled={busy} onClick={()=>confirm==="delete"&&old?void remove(old.id,()=>onDone("")):(forget(),close())}>{confirm==="delete"?"휴지통으로 이동":"버리기"}</button></div></> :
            <Button className="action primary" leftSection={<Icon name="check"/>} disabled={busy} type="submit">{busy?"저장 중…":old?"수정 완료":files.length>1?files.length+"건 저장":"기록 저장"}</Button>}
        </footer>
      </form>
    </dialog>
  }
  const posts=useMemo(()=>entries.filter(row=>!row.trashed).map(asPost),[entries]);
  function session(){
    const expected=new Map(entries.map(row=>[row.id,row.revision??0]));
    return {
      async patch(ids:number[],data:Patch){
        const updated=stamp()
        try{
          await transaction("readwrite",store=>{
            for(const id of ids){
              const request=store.get(id)
              request.onsuccess=()=>{
                const record:Entry=request.result
                if(!record||record.trashed||expected.get(id)!==(record.revision??0)){store.transaction.abort();return}
                store.put({...record,...data,updated,revision:(record.revision??0)+1})
              }
            }
          })
        }catch{throw Error("다른 창에서 바뀐 기록이나 저장 공간을 확인하고 작업실을 다시 여세요.")}
        ids.forEach(id=>expected.set(id,expected.get(id)!+1))
        await refresh()
      },
      async importFiles(files:File[],info:Patch&{site:string}){
        for(const file of files)await verifyPhoto(file)
        await transaction("readwrite",(store,photos)=>{
          for(const file of files){
            const row=store.add({...info,date:stamp(),updated:"",filename:file.name})
            row.onsuccess=()=>photos.add(file,row.result)
          }
        })
        await refresh()
      }
    }
  }
  return {posts,error,ready,open,editSite,render,session,trashPage,trashCount:trash.length,resetTrash:()=>{setTrashQuery("");setNotice("");setPurge(undefined)}};
}
