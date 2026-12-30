import React,{useEffect,useRef,useState} from "react"
import {createRoot} from "react-dom/client"
import QRCode from "qrcode"
import {IconX,IconPhoto,IconCalendar,IconReport,IconEdit,IconUsers,IconArrowLeft,IconArrowRight} from "@tabler/icons-react"
import {Editor} from "./Editor"
import {Camera} from "./Camera"
import {Team} from "./Team"
import {bitmap,canvas,defaults,fit,jpeg,layout,photo,renderPage,save,type Item,type Options,type Patch,type Session} from "./media"
import {recommend} from "./visual"

const day=(p:Item)=>p.date.slice(0,10).replace(/[./]/g,"-")
const phases=["작업 전","작업 중","작업 후","완료"]
function stored():Options{
 try{return {...defaults,...JSON.parse(localStorage.getItem("siteboard.report")||"{}"),overrides:{}}}catch{return defaults}
}
function Thumb({p,blob}:{p:Item;blob?:Blob}){
 const [url,set]=useState("")
 const ref=useRef<HTMLSpanElement>(null)
 useEffect(()=>{
  let live=true,src=""
  const observer=new IntersectionObserver(entries=>{
   if(!entries.some(e=>e.isIntersecting))return
   observer.disconnect()
   void (blob?Promise.resolve(blob):photo(p)).then(file=>bitmap(file,240)).then(jpeg).then(b=>{if(live){src=URL.createObjectURL(b);set(src)}}).catch(()=>{})
  })
  observer.observe(ref.current!)
  return()=>{observer.disconnect();live=false;if(src)URL.revokeObjectURL(src)}
 },[p,blob])
 return <span className="thumb" ref={ref}>{url?<img src={url} alt=""/>:<IconPhoto/>}</span>
}
function Report({items,load,move}:{items:Item[];load:(p:Item)=>Promise<Blob>;move:(a:number,b:number)=>void}){
 const [o,set]=useState(stored),[page,setPage]=useState(0),[msg,say]=useState(""),[busy,lock]=useState(false)
 const [drag,grab]=useState<number>()
 const pages=layout(items,o.count,o.overrides),i=Math.min(page,pages.length-1)
 const preview=useRef<HTMLDivElement>(null)
 const change=(v:Partial<Options>)=>{set({...o,...v});say("")}
 useEffect(()=>{
  let live=true
  preview.current?.replaceChildren()
  if(i>=0)void renderPage(pages[i],i,pages.length,o,load).then(c=>{if(live)preview.current?.replaceChildren(c)}).catch(()=>{if(live)say("미리보기에 필요한 사진을 열 수 없습니다.")})
  return()=>{live=false}
 },[o,items.map(p=>p.id).join(","),i])
 const counts=[1,2,3,4,6].map(n=><option key={n} value={n}>{n}장</option>)
 async function download(ext:string){
  lock(true);say("문서 모듈 준비 중")
  try{
   if(!window.siteboardOutput)await new Promise<void>((resolve,reject)=>{
    const s=document.createElement("script");s.src="./office.js";s.onload=()=>resolve();s.onerror=reject;document.head.appendChild(s)
   })
   await window.siteboardOutput!(ext,items,o,load,say)
   say(window.StudioHost?"다운로드/SITEBOARD에 저장했습니다.":"다운로드를 시작했습니다.")
  }catch{say("파일을 내보내지 못했습니다. 사진 연결 상태와 저장 공간을 확인하세요.")}finally{lock(false)}
 }
 return <section><fieldset disabled={busy}><h3>문서 양식</h3>
 <div className="two"><label>제목<input value={o.title} onChange={e=>change({title:e.target.value})}/></label>
 <label>회사명<input value={o.company} onChange={e=>change({company:e.target.value})}/></label>
 <label>용지 방향<select value={Number(o.wide)} onChange={e=>change({wide:e.target.value==="1"})}><option value={0}>A4 세로</option><option value={1}>A4 가로</option></select></label>
 <label>기본 배치<select value={o.count} onChange={e=>{change({count:+e.target.value,overrides:{}});setPage(0)}}>{counts}</select></label></div>
 <div className="buttons">{([["date","등록일"],["location","위치"],["memo","메모"],["approval","결재란"]] as const).map(([k,label])=><button key={k} aria-pressed={o[k]} onClick={()=>change({[k]:!o[k]})}>{label}</button>)}</div>
 {<label>회사 로고<input type="file" accept="image/*" onChange={async e=>{try{const f=e.target.files?.[0];if(f)change({logo:(await bitmap(f,260)).toDataURL("image/jpeg")})}catch{say("로고 파일을 확인하세요.")}}}/></label>}
 <div className="buttons">{o.logo&&<button onClick={()=>change({logo:""})}>로고 제거</button>}
 <button onClick={()=>{try{localStorage.setItem("siteboard.report",JSON.stringify({...o,overrides:{}}));say("기본 양식을 저장했습니다.")}catch{say("양식을 저장할 수 없습니다.")}}}>기본 양식 저장</button></div>
 {i>=0&&<><h3>사진 순서</h3>
 <div className="order">{items.map((p,k)=><div key={p.id} draggable onDragStart={()=>grab(k)} onDragOver={e=>e.preventDefault()} onDrop={()=>{if(drag!=null)move(drag,k);grab(undefined)}}>
 <Thumb p={p}/><b>{k+1}</b><button aria-label={k+1+"번 앞으로"} disabled={!k} onClick={()=>move(k,k-1)}>←</button><button aria-label={k+1+"번 뒤로"} disabled={k===items.length-1} onClick={()=>move(k,k+1)}>→</button></div>)}</div>
 <div className="buttons"><button disabled={!i} aria-label="이전 쪽" onClick={()=>setPage(i-1)}><IconArrowLeft/></button>{i+1} / {pages.length}쪽
 <button disabled={i===pages.length-1} aria-label="다음 쪽" onClick={()=>setPage(i+1)}><IconArrowRight/></button>
 <select aria-label="이 쪽 배치" value={o.overrides[i]||o.count} onChange={e=>change({overrides:{...o.overrides,[i]:+e.target.value}})}>{counts}</select></div>
 <div className="paper" ref={preview}/>
 <p>PDF와 워드는 화면 배치를 유지합니다. 긴 설명은 3줄까지 표시합니다. 엑셀은 사진과 전체 설명을 행별로 저장합니다.</p>
 <div className="buttons">{["pdf","xlsx","docx"].map(ext=><button className="primary" key={ext} onClick={()=>download(ext)}>{ext.toUpperCase()}</button>)}</div></>}
 </fieldset><p role="status">{msg}</p></section>
}
const tools=[["작업 관리",IconCalendar],["보고서",IconReport],["사진 편집",IconEdit],["QR · 공유",IconUsers]] as const
function Studio({session:s}:{session:Session}){
 const [rows,setRows]=useState(s.posts),[ids,choose]=useState(s.ids),[tab,open]=useState(s.ids.length?1:0)
 const [site,scope]=useState(s.ids.length?"":s.site),[date,setDate]=useState(""),[query,search]=useState(""),[group,filter]=useState("")
 const [patch,fields]=useState<Patch>({}),[status,say]=useState(""),[qr,code]=useState("")
 const [edits,edit]=useState(new Map<number,Blob>()),[active,pick]=useState(0),[loading,lock]=useState(false)
 const [duplicate,mark]=useState<number[]>(),[offset,more]=useState(36)
 const selected=ids.map(id=>rows.find(p=>p.id===id)).filter((p):p is Item=>!!p)
 const item=selected[Math.min(active,selected.length-1)]
 const sites=[...new Set(rows.map(p=>p.site))],local=rows.filter(p=>!site||site===p.site)
 const groups=[...new Set(local.map(p=>p.group).filter(Boolean))]
 const [stage,setStage]=useState("")
 const found=local.filter(p=>(!stage||p.phase===stage)&&(!duplicate||duplicate.includes(p.id))&&(!date||day(p)===date)&&(!group||p.group===group)&&[p.site,p.caption,p.description,p.location,p.memo,p.phase,p.group].join(" ").toLowerCase().includes(query.trim().toLowerCase()))
 const load=(p:Item)=>Promise.resolve(edits.get(p.id)||photo(p))
 const [month,setMonth]=useState(day(local[0]||{date:new Date().toISOString()} as Item).slice(0,7))
 const [year,m]=month.split("-").map(Number)
 const [grid,toggleGrid]=useState(false)
 const [confirm,ask]=useState(false)
 const [suggestions,suggest]=useState<string[]>([])
 useEffect(()=>{if(!site){code("");return}
  const url=new URL("https://leean0121.github.io/siteboard/");url.hash="sites?find="+encodeURIComponent(site)
  let ok=true;QRCode.toDataURL(url.href,{width:320,margin:2}).then(v=>{if(ok)code(v)}).catch(()=>code(""))
  return()=>{ok=false}
 },[site])
 useEffect(()=>{ask(false);suggest([])},[ids,patch,tab])
 async function job(run:()=>Promise<string>){
  if(loading)return;lock(true);say("처리 중…")
  try{say(await run())}catch(e){say(e instanceof Error?e.message:"작업에 실패했습니다.")}finally{lock(false)}
 }
 async function compare(){
  const c=canvas(2000,940),g=c.getContext("2d")!;g.fillStyle="#142843";g.fillRect(0,0,c.width,c.height)
  for(const [k,p] of selected.entries()){
   const w=2000/selected.length
   fit(g,await bitmap(await load(p)),k*w+12,16,w-24,815)
   g.fillStyle="white";g.font="bold 34px Pretendard, sans-serif";g.fillText((p.phase||String(k+1))+" · "+p.caption,k*w+24,885,w-48)
  }
  await save(await jpeg(c),"jpg","작업비교");return "비교 사진을 내보냈습니다."
 }
 return <div className="shell">
 <header><h2>현장 작업실</h2><button aria-label="작업실 닫기" onClick={()=>{if(!edits.size||window.confirm("적용한 편집은 작업실을 닫으면 사라집니다. 닫을까요?"))s.close()}}><IconX/></button></header>
 <nav>{tools.map(([text,I],i)=><button key={text} aria-pressed={tab===i} onClick={()=>{open(i);say("")}}><I/>{text}</button>)}</nav>
 <main><aside>
 <select value={site} aria-label="작업 현장" onChange={e=>{scope(e.target.value);setStage("");filter("");setDate("");mark(undefined)}}><option value="">전체 현장</option>{sites.map(v=><option key={v}>{v}</option>)}</select>
 <input type="search" aria-label="작업실 검색" placeholder="작업, 그룹, 위치, 메모 검색" value={query} onChange={e=>search(e.target.value)}/>
 <div className="buttons"><b>{found.length}건 · 선택 {ids.length}장</b>
 <button onClick={()=>choose(found.slice(0,200).map(p=>p.id))}>{found.length>200?"첫 200장":"전체 선택"}</button>
 <button disabled={!ids.length} onClick={()=>choose([])}>해제</button></div>
 {ids.some(id=>!found.some(p=>p.id===id))&&<p>검색 결과 밖의 선택도 포함됩니다.</p>}
 {(date||group||stage||duplicate)&&<button onClick={()=>{mark(undefined);setDate("");filter("");setStage("")}}>조건 해제 {stage} {date} {group}</button>}
 <div className="choices">{found.slice(0,offset).map(p=><button key={p.id} aria-pressed={ids.includes(p.id)} disabled={ids.length>=200&&!ids.includes(p.id)} onClick={()=>choose(ids.includes(p.id)?ids.filter(i=>i!==p.id):[...ids,p.id])}><Thumb p={p} blob={edits.get(p.id)}/><span>{p.caption}<small>{day(p)} · {p.phase||p.site}</small></span>{ids.includes(p.id)&&<b>{ids.indexOf(p.id)+1}</b>}</button>)}
 {offset<found.length&&<button onClick={()=>more(offset+36)}>더 보기</button>}</div>
 </aside>
 <article>
 {tab===0&&<>
 <h3>{site||"전체 현장"} · {local.length}건</h3>
 <div className="summary">{phases.map(v=><button key={v} aria-pressed={stage===v} onClick={()=>setStage(stage===v?"":v)}>{v}<b>{local.filter(p=>p.phase===v).length}</b></button>)}</div>
 <div className="buttons"><button aria-expanded={grid} onClick={()=>toggleGrid(!grid)}>기록 달력</button>
 <button disabled={loading} onClick={()=>job(async()=>{
  const hashes=new Map<string,number[]>()
  for(const p of local){
   const key=Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256",await (await photo(p)).arrayBuffer()))).join(".")
   const set=hashes.get(key)||[];set.push(p.id);hashes.set(key,set)
  }
  const matches=[...hashes.values()].filter(v=>v.length>1).flat();if(matches.length)mark(matches)
  return "파일이 같은 사진 "+matches.length+"장 · 자동 삭제하지 않습니다."
 })}>중복 사진 찾기</button></div>
 {grid&&<><input type="month" aria-label="기록 월" value={month} onChange={e=>{if(e.target.value)setMonth(e.target.value)}}/>
 <div className="calendar">{[..."일월화수목금토"].map(d=><b key={d}>{d}</b>)}
 {Array.from({length:new Date(year,m,0).getDate()},(_,i)=>{
 const d=month+"-"+String(i+1).padStart(2,"0"),n=local.filter(p=>day(p)===d).length
 return <button key={d} disabled={!n} aria-pressed={date===d} style={i?{}:{gridColumnStart:new Date(year,m-1,1).getDay()+1}} onClick={()=>setDate(date===d?"":d)}>{i+1}{!!n&&<small>{n}건</small>}</button>
 })}</div></>}
 {!!groups.length&&<select aria-label="작업 그룹" value={group} onChange={e=>filter(e.target.value)}><option value="">모든 작업 그룹</option>{groups.map(g=><option key={g}>{g}</option>)}</select>}
 {s.patch?<><h3>선택 기록 일괄 수정</h3><p>입력한 정보만 변경합니다. 원본과 사진에 찍힌 보드는 유지됩니다.</p>
 {(["group","description","location","memo"] as const).map((k,i)=><label key={k}>{["작업 그룹","작업 내용","상세 위치","메모"][i]}<input maxLength={500} value={patch[k]||""} onChange={e=>fields({...patch,[k]:e.target.value})}/></label>)}
 <label>작업 단계<select value={patch.phase||""} onChange={e=>fields({...patch,phase:e.target.value})}><option value="">변경 안 함</option>{phases.map(v=><option key={v}>{v}</option>)}</select></label>
 <div className="buttons"><button disabled={!item||loading} onClick={()=>job(async()=>{
  const list=await recommend(await load(item),rows.filter(p=>p.id!==item.id));suggest(list)
  return list.length?"유사 사진 기반 추천 · 직접 선택하세요.":"작업 내용이 있는 다른 사진이 필요합니다."
 })}>유사 사진으로 작업 추천</button>
 {suggestions.map(v=><button key={v} onClick={()=>fields({...patch,description:v})}>{v}</button>)}
 <button disabled={loading||!ids.length||!Object.values(patch).some(v=>v?.trim())} className="primary" onClick={()=>{
  if(!confirm){ask(true);return}
  const data=Object.fromEntries(Object.entries(patch).filter(([,v])=>v?.trim()))
  void job(async()=>{
   await s.patch!(ids,data)
   setRows(rows.map(p=>ids.includes(p.id)?{...p,...data,caption:data.description||p.caption}:p))
   fields({});return ids.length+"건에 적용했습니다."
  })
 }}>{confirm?ids.length+"건 변경 확정":"변경 검토"}</button></div></>:<p>이 자료는 읽기 전용입니다. 원본 변경 없이 보고서를 만들 수 있습니다.</p>}
 </>}
 {tab===1&&<Report items={selected} load={load} move={(a,b)=>{const copy=[...ids];copy.splice(b,0,...copy.splice(a,1));choose(copy)}}/>}
 {tab===2&&item&&<>
 <select value={item.id} aria-label="편집 사진" onChange={e=>pick(ids.indexOf(+e.target.value))}>{selected.map((p,i)=><option key={p.id} value={p.id}>{i+1}. {p.caption}</option>)}</select>
 {!window.StudioHost&&<Camera key={"guide"+item.id} item={item} receive={s.importFiles}/>}
 <Editor key={item.id} item={item} load={()=>load(item)} commit={blob=>edit(new Map(edits).set(item.id,blob))}/>
 <div className="buttons"><button disabled={!edits.has(item.id)} onClick={()=>{const a=new Map(edits);a.delete(item.id);edit(a);pick(0);open(0)}}>원본으로 복귀</button>
 <button disabled={![2,3].includes(ids.length)||loading} onClick={()=>job(compare)}>2~3장 비교 합성</button></div></>}
 {(tab===1||tab===2)&&!item&&<p>먼저 작업할 사진을 선택하세요.</p>}
 {tab===3&&<>{qr?<><h3>현장 바로가기</h3><img className="qr" src={qr} alt="현장 검색 QR 코드"/><p>현장 이름만 포함합니다. 기록을 가진 기기에서 검색하세요.</p><button onClick={()=>job(async()=>{await save(await (await fetch(qr)).blob(),"png","현장QR");return "QR을 저장했습니다."})}>QR 저장</button></>:<p>QR을 만들려면 현장을 선택하세요.</p>}
 {!window.StudioHost&&<Team items={selected} load={load} receive={s.importFiles}/>}</>}
 <p role="status">{status}</p>
 </article></main></div>
}
window.launchStudio=session=>{
 const dialog=document.createElement("dialog");dialog.className="studio";document.body.append(dialog)
 const root=createRoot(dialog)
 const close=()=>{root.unmount();dialog.remove();session.close()}
 dialog.addEventListener("cancel",e=>{e.preventDefault();if(window.confirm("작업실을 닫을까요? 저장하지 않은 편집은 사라집니다."))close()})
 root.render(<Studio session={{...session,close}}/>);dialog.showModal()
}
if(window.StudioHost){
 const host=window.StudioHost
 const {posts,site,ids}=JSON.parse(host.read())
 window.launchStudio({posts,site,ids,patch:async(ids,data)=>{if(host.update(JSON.stringify({ids,data}))!=="ok")throw Error("변경 실패 · 기록을 다시 확인하세요.")},close:()=>host.exit()})
}
