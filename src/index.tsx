import { preference, setPreference, applyTextSize } from "./viewPreferences";
import { Button, Paper, Switch, UnstyledButton } from "@mantine/core";
import { UiProvider } from "./UiProvider";
import { activeDriveAccess, cacheDriveList, cachedDriveList, latestDriveBackup, resumeDriveView, saveDrivePosition, setDriveView } from "./siteboardDrive";
import { DriveImport, type DriveImportResult } from "./DriveImport";
import { readSiteboardCsv, downloadSiteboardCsv } from "./siteboardCsv";
import { useKeyboardVisibility } from "./keyboard";
import { Icon } from "./icons";
import { Fragment, useMemo, useLayoutEffect, useEffect, useRef, useState } from "react";
import type { ReactNode } from "react";
import { createRoot } from "react-dom/client";
import { appearanceOptions, applyAppearance, type AppearanceKey } from "./appearance";

import { PhotoViewer } from "./PhotoViewer";
import { StartScreen } from "./StartScreen";
import { useDeviceRecords } from "./browserRecords";
declare const __BROWSER__: boolean;
export type Post = {
  id: number;
  site: string;
  caption: string;
  date: string;
  location: string;
  description?: string;
  memo?: string;
  fields?: string[];
  csvDetails?: [string, string][];
  loadPhoto?: (signal: AbortSignal) => Promise<Blob>;
  fromDrive?: boolean;
  exportFields?: Record<string, string>;
  csvRow?: string[];
};
type Schedule = { id: number; site: string; note: string; date: string };
type ProjectMeta = {
  title: string;
  status: string;
  favorite: boolean;
  reminderHour: number;
};
type Data = {
  posts: Post[];
  drafts?: string[];
  trash?: Omit<Post, "location">[];
  schedule: Schedule[];
  site: string;
  mode: AppearanceKey;
  systemDark?: boolean;
  webFeatures?: number;
  meta?: ProjectMeta[];
  csvColumns?: string[];
  privacy?: Record<string, boolean>;
};
type Args = Record<string, string | number | boolean>;
const routes = {
  home: "홈",
  sites: "현장",
  records: "기록",
  settings: "설정",
};
const subpages = ["site", "appearance", "privacy", "trash", "recordForm", "drive"];
function href(action: string, args: Args = {}, web = false) {
  const params = new URLSearchParams(
    Object.entries(args).map(([k, v]) => [k, String(v)]),
  );
  if (web && subpages.includes(action)) return `#${action}?${params}`;
  params.set("do", action);
  return `/action?${params}`;
}
function Action({
  action,
  args,
  web,
  className = "action",
  children,
}: {
  action: string;
  args?: Args;
  web?: boolean;
  className?: string;
  children: ReactNode;
}) {
  if (className.includes("primary")) {
    return <Button component="a" className={className} href={href(action, args, web)}>{children}</Button>;
  }
  return (
    <UnstyledButton component="a" className={className} href={href(action, args, web)}>
      {children}
    </UnstyledButton>
  );
}
function Row({
  label,
  sub,
  action,
  args,
  web,
  icon,
}: {
  label: string;
  sub?: string;
  icon?: React.ComponentProps<typeof Icon>["name"];
  action: string;
  args?: Args;
  web?: boolean;
}) {
  return (
    <Action action={action} args={args} web={web} className="item">
      {icon && <span className="rowIcon"><Icon name={icon} /></span>}
      <span>
        <b>{label}</b>
        {sub && <small>{sub}</small>}
      </span>
      <Icon name="right" />
    </Action>
  );
}
function DrivePhoto({ post, hero, decorative }: { post: Post; hero: boolean; decorative: boolean }) {
  const area = useRef<HTMLSpanElement>(null);
  const load = post.loadPhoto;
  const [loaded, setLoaded] = useState<{load: typeof load; src: string}>();
  const src = loaded?.load === load ? loaded?.src : undefined;
  useEffect(() => {
    const element = area.current;
    if (!element || !load) return;
    const abort = new AbortController();
    let objectUrl: string | undefined;
    const observer = new IntersectionObserver(entries => {
      if (!entries.some(entry => entry.isIntersecting)) return;
      observer.disconnect();
      void load(abort.signal).then(blob => {
        if (abort.signal.aborted) return;
        objectUrl = URL.createObjectURL(blob);
        setLoaded({load, src:objectUrl});
      }).catch(() => {
        if (!abort.signal.aborted && activeDriveAccess()) window.dispatchEvent(new Event("siteboard:drive-photo-error"));
      });
    }, {rootMargin: "160px"});
    observer.observe(element);
    return () => {
      abort.abort();
      observer.disconnect();
      if (objectUrl) URL.revokeObjectURL(objectUrl);
    };
  }, [load]);
  return src ? <img className={hero ? "hero" : undefined} src={src} alt={decorative ? "" : post.caption}
    onError={() => setLoaded(undefined)} /> : <span ref={area} className={hero ? "photoFallback hero" : "photoFallback"}
      aria-hidden={decorative || undefined}><Icon name="gallery" /></span>;
}
function Photo({ post, hero = false, decorative = false }: { post: Post; hero?: boolean; decorative?: boolean }) {
  const [unavailable, setUnavailable] = useState<number>();
  if (post.loadPhoto) return <DrivePhoto key={post.id} post={post} hero={hero} decorative={decorative} />;
  if (unavailable === post.id || post.fromDrive) return <span className={hero ? "photoFallback hero" : "photoFallback"} role={decorative ? undefined : "img"} aria-hidden={decorative || undefined} aria-label={decorative ? undefined : `${post.caption} · 사진 없음`}><Icon name="gallery" /></span>;
  return (
    <img
      className={hero ? "hero" : undefined}
      src={browserMode ? (post.id === 1 ? "./preview-site.jpg" : `./preview-${post.id}.jpg`) : `/photo/${post.id}`}
      alt={decorative ? "" : post.caption}
      loading="lazy"
      onError={() => setUnavailable(post.id)}
    />
  );
}
function recordTitle(post: Post) {
  return post.caption === post.site && post.location ? post.location : post.caption;
}
function RecordCaption({ post, detail }: { post: Post; detail?: string }) {
  const title = recordTitle(post);
  const context = [post.location !== title && post.location, detail].filter(Boolean).join(" · ");
  const time = post.date.split(/[ T]/)[1];
  return <span className="recordCaption">
    <b>{title}</b>
    {context && <small>{context}</small>}
    {time && <small className="datePart">{time}</small>}
  </span>;
}
function RecordCard({ post, detail, latest }: { post: Post; detail?: string; latest?:boolean }) {
  return (
    <Action action="detail" args={{id:post.id}} className={latest?"item siteCover":"item"}>
      {post.csvRow ? <Icon name="records" /> : <Photo post={post} decorative />}
      <RecordCaption post={post} detail={detail ?? recordDay(post)} />
      <Icon name="right" />
    </Action>
  );
}
function Search({
  label,
  value,
  onChange,
  fieldRef,
}: {
  label: string;
  value: string;
  onChange: (v: string) => void;
  fieldRef?: React.Ref<HTMLInputElement>;
}) {
  const fallback=useRef<HTMLInputElement>(null);
  const input=fieldRef || fallback;
  return <div className="workspaceSearch">
    <Icon name="search"/>
    <input type="search" ref={input} enterKeyHint="search" placeholder={label} aria-label={label}
      value={value} onChange={event=>onChange(event.currentTarget.value)}
      onKeyDown={event=>{
        if(event.nativeEvent.isComposing)return;
        if(event.key==="Enter")event.currentTarget.blur();
        if(event.key==="Escape" && value){event.preventDefault();onChange("")}
      }}/>
    {value && <button type="button" aria-label="검색어 지우기" onClick={()=>{
      onChange("");
      if(typeof input!=="function")input.current?.focus();
    }}><Icon name="close"/></button>}
  </div>;
}
const normalize=(text:string)=>text.normalize("NFC").toLocaleLowerCase().replace(/\s+/g,"");
const contains = (text: string, query: string) => normalize(text).includes(normalize(query));
const Empty = ({ children }: { children: ReactNode }) => (
  <p className="empty">{children}</p>
);
function siteNames(data: Data) {
  return [...new Set([...data.posts.map(p => p.site), ...(data.meta ?? []).map(m => m.title)])];
}
function Capture({ site, data }: { site: string; data: Data }) {
  if (browserMode) return null;
  if ((data.webFeatures ?? 0)>=4) return site ? null : <div className="dock">
    <Action action="registerSite" className="action primary">첫 현장 등록</Action>
  </div>;
  return <div className="dock row">
    <Action action="camera" args={{site}} className="action primary">사진 촬영</Action>
    <Action action="gallery" args={{site}}>앨범</Action>
  </div>;
}
function groupBy<T>(items: T[], key: (value: T) => string) {
  const groups = new Map<string, T[]>();
  for (const value of items) {
    const id = key(value);
    const group = groups.get(id);
    if (group) group.push(value);
    else groups.set(id, [value]);
  }
  return [...groups];
}

function Finder({data,value,setValue}:{data:Data;value:string;setValue:(s:string)=>void}) {
  const input=useRef<HTMLInputElement>(null);
  const q=value.trim();
  const version=data.webFeatures??0;
  useEffect(()=>{
    const keyboard=(event:KeyboardEvent)=>{
      if ((event.metaKey||event.ctrlKey)&&event.key.toLowerCase()==="k"&&!document.querySelector("dialog[open]")) {
        event.preventDefault();
        input.current?.focus();
      }
    };
    window.addEventListener("keydown",keyboard);
    return ()=>window.removeEventListener("keydown",keyboard);
  },[]);
  const matches=(text:string)=>q.split(/\s+/).every(word=>contains(text,word));
  const sites=q ? siteNames(data).filter(name=>matches(name)) : [];
  const records=q ? filterPosts(data.posts,new URLSearchParams({q})) : [];
  const commands=[
    ["현장 관리", "#sites","현장 등록 수정"],
    ["설정","#settings","환경 설정"],
    ["화면 모드",browserMode?"#settings":"#settings?panel=display","테마 다크 라이트 시스템 자동 글자 크기"],
    ["휴지통","#trash","삭제 사진 복구"],
    ["Google Drive",browserMode?"#drive":href("cloud"),"구글 드라이브 백업 복원"],
    ...(!browserMode && version>=2 ? [
      ...formOptions.map(([label,action,terms])=>[label,href(action),terms]),
      ["점검 달력",href("calendar"),"점검 일정"],
      ["촬영 및 개인정보","#settings?panel=camera","GPS 위치 개인정보 카메라 얼굴 보호"],
      ["알림 설정",href("notifications"),"점검 알림"],
      ["설정 백업 및 복원",href("backup"),"양식 백업"],
      ["앱 정보 및 권한",href("info"),"버전 권한"]
    ]:[])
  ].filter(([label,,terms])=>matches(label+" "+terms));
  const all="#records?"+new URLSearchParams({q});
  return <div className="finder" role="search" onKeyDown={event=>{
    if(event.key==="Escape"){setValue("");input.current?.blur()}
  }}>
    <Search label="현장, 작업 내용, 메뉴 검색" value={value} onChange={setValue} fieldRef={input}/>
    {q && <section className="finderResults" aria-label="통합 검색 결과">
      <div className="row"><b role="status">현장 {sites.length} · 기록 {records.length} · 메뉴 {commands.length}</b>
        <button className="link" onClick={()=>setValue("")}>닫기</button></div>
      {commands.map(([label,url])=><a className="foundMenu" key={label} href={url}><Icon name="open"/>{label}</a>)}
      {sites.slice(0,5).map(site=><a className="item" key={site} href={"#records?"+new URLSearchParams({site})}>
        <Icon name="sites"/><span>{site}</span><small>기록 보기</small><Icon name="right"/></a>)}
      {records.slice(0,6).map(post=><RecordCard key={post.id} post={post} detail={post.site+" · "+recordDay(post)}/>)}
      {!!records.length && <a className="link allResults" href={all}>기록 {records.length}건 모두 보기 <Icon name="right"/></a>}
      {!commands.length&&!sites.length&&!records.length && <p>일치하는 항목이 없습니다. 검색어를 줄여보세요.</p>}
    </section>}
  </div>;
}

type Shortcut={id:string;label:string;url:string;icon:React.ComponentProps<typeof Icon>["name"]};

function Shortcuts({data,site,recordsHref,hasPosts}:{data:Data;site:string;recordsHref:string;hasPosts:boolean}){
  const version=data.webFeatures??0;
  const menu:Shortcut[]=[];
  const add=(id:string,label:string,url:string,icon:Shortcut["icon"])=>menu.push({id,label,url,icon});
  if(!browserMode && site && version>=8)add("photo","사진 등록",href("importPhoto",{site}),"importPhoto");
  if(hasPosts && !data.csvColumns && version>=6)add("pdf","사진대지",recordsHref+"&select=pdf","pdf");
  if(!browserMode)add("schedule","점검 일정",href("schedule"),"date");
  add("drive","Drive",browserMode?"#drive":href("cloud"),"cloud");
  if(!browserMode && version>=9 && site)add("album","자동 등록",href("importSiteboardAlbum",{site}),"albumScan");
  if(!browserMode && version>=2){
    add("template","템플릿",href("templates"),"templates");
    add("watermark","워터마크",href("watermark"),"watermark");
    add("fields","입력 항목",href("fields"),"fields");
  }
  if(browserMode || version>=3)add("trash","휴지통","#trash","delete");
  if(site)add("records","현장 기록",recordsHref,"records");
  if(version>=2)add("mode","화면 모드",browserMode?"#settings":"#settings?panel=display","appearance");
  const [saved,setSaved]=useState<string[]>(()=>{
    try{
      const ids:unknown=JSON.parse(preference("shortcuts.v1")||"null");
      return Array.isArray(ids)?Array.from(new Set(ids.filter(id=>typeof id==="string"))).slice(0,3):[];
    }catch{return []}
  });
  const chosen=saved.map(id=>menu.find(item=>item.id===id)).filter((item):item is Shortcut=>!!item);
  const active=[...chosen,...menu.filter(item=>!chosen.includes(item))].slice(0,3);
  const [draft,setDraft]=useState<string[]>([]);
  const [failed,setFailed]=useState(false);
  const dialog=useRef<HTMLDialogElement>(null);
  return <>
    <nav className="siteActions" aria-label="바로가기">
      {active.map(({id,url,icon,label})=><a key={id} href={url} className={id==="photo"?"importShortcut":id==="schedule"?"scheduleShortcut":undefined}><Icon name={icon}/>{label}</a>)}
      <button className="customize" aria-haspopup="dialog" onClick={()=>{
        setDraft(active.map(item=>item.id));setFailed(false);dialog.current?.showModal();dialog.current?.scrollTo(0,0)
      }}><Icon name="fields"/>편집</button>
    </nav>
    <dialog className="siteDialog shortcuts" ref={dialog} aria-labelledby="shortcuts-title">
      <div className="row"><h2 id="shortcuts-title">홈 바로가기</h2><button className="link" aria-label="닫기" onClick={()=>dialog.current?.close()}><Icon name="close"/></button></div>
      <p role="status">{draft.length===3?"먼저 바꿀 항목을 눌러 해제하세요.":"선택한 순서대로 표시해요."} {draft.length} / 3개</p>
      <div className="shortcutGrid">{menu.map(({id,icon,label})=>{
        const index=draft.indexOf(id);
        return <button key={id} aria-pressed={index>=0} disabled={index<0 && draft.length===3} onClick={()=>setDraft(index<0?[...draft,id]:draft.filter(v=>v!==id))}>
          <Icon name={icon}/>{label}{index>=0 && <b>{index+1}</b>}
        </button>
      })}</div>
      {failed && <p role="alert">저장 공간이 차단되어 이번 실행에만 적용됩니다.</p>}
      <footer><button onClick={()=>setDraft(menu.slice(0,3).map(item=>item.id))}>기본값</button>
        <button className="action primary" disabled={draft.length!==3} onClick={()=>{
          const stored=setPreference("shortcuts.v1",JSON.stringify(draft));
          setSaved(draft);setFailed(!stored);
          if(stored)dialog.current?.close();
        }}>3개 저장</button></footer>
    </dialog>
  </>;
}

function Notebook({ data, imported, finder }: { data: Data; imported?: boolean; finder:ReactNode }) {
  const names = siteNames(data);
  const site = names.includes(data.site) ? data.site : names[0] ?? "";
  const posts = data.posts.filter(post => post.site === site);
  const meta = data.meta?.find(item => item.title === site);
  const recordsHref = imported ? "#records?scope=current" : "#records?site=" + encodeURIComponent(site);
  const [featured,...recent] = posts;
  const [compact,setCompact]=useState(()=>{
    try{return preference("recent")==="list"}catch{return false}
  });
  const weekStart = localDay(-6), today = localDay(0);
  const version = data.webFeatures ?? 0;
  const next = !browserMode && data.schedule?.find(entry => entry.site === site);
  return <>
    {finder}
    <section className="siteSummary" aria-label="현재 현장">
      <div className="siteOverview">
        <div className="row siteIntro">

        <div className="siteLabel">
          <small><Icon name="sites"/> {meta?.favorite ? "즐겨찾는 현장" : "현재 현장"}{meta?.status && " · "+meta.status}</small>
          {site ? <a className="siteButton" href="#sites" aria-label={site+" 현장 전환"}><b>{site}</b><Icon name="down"/></a> : <h1>현장을 등록하세요</h1>}
        </div>
        {!browserMode && site && <a className="manageSite" href={href("site",{site},version>=2)}><Icon name="settings"/>관리</a>}
      </div>
      {featured ? <Paper className="summaryPanel">
        <nav className="siteStats" aria-label="기간별 현장 기록">
          {[
            ["오늘","today",posts.filter(p=>recordDay(p)===today).length],
            ["최근 7일","week",posts.filter(p=>recordDay(p)>=weekStart && recordDay(p)<=today).length],
            ["전체 기록","",posts.length],
          ].map(([label,period,count])=><a key={label} href={recordsHref+(period?"&period="+period:"")}>
            <span>{label}</span><b>{count}<small>건</small></b>
          </a>)}
        </nav>
      </Paper> : <div className="emptyStart"><Icon name="camera"/><h2>{site ? "첫 기록을 남겨보세요" : "아직 현장이 없어요"}</h2>
        <p>{browserMode ? "기록을 불러오거나 다른 현장을 선택하세요." : "현장과 작업 내용을 입력하고 사진을 추가하세요."}</p></div>}
      </div>
      <Shortcuts data={data} site={site} recordsHref={recordsHref} hasPosts={!!featured}/>
      {data.drafts?.includes(site) && <p className="draftStatus" role="status">작성 중인 기록이 있어요.</p>}
      {next && <Action className="inspection" action="calendar"><Icon name="date"/><span><small>다음 점검 · {next.date}</small><b>{next.note || site}</b></span><Icon name="right"/></Action>}
    </section>
    {featured && <section className="workLog" aria-labelledby="work-log-heading">
      <div className="row workLogHeading">
        <h2 id="work-log-heading">최근 작업</h2>
        <button className="link" onClick={()=>{
          try{setPreference("recent",compact?"photos":"list")}catch{}
          setCompact(!compact)
        }}>{compact?"사진 보기":"목록 보기"}</button>
      </div>
      <div className={compact?"list recentList":"recentGallery"}>
        {[featured,...recent.slice(0,5)].map((post,index) =>
          <RecordCard key={post.id} post={post} latest={!index}/>)}
      </div>
      {posts.length>6 && <a className="browseAll" href={recordsHref}>기록 {posts.length}건 모두 보기<Icon name="right"/></a>}
    </section>}
    <Capture site={site} data={data}/>
  </>;
}

function Sites({ data, openSite,editSite,compose }: { data: Data; compose?:(site:string)=>void; editSite?:(site:string)=>void; openSite?: (site: string, records?: boolean) => void }) {
  const [query,setQuery] = useState(()=>new URLSearchParams(location.hash.split("?")[1]).get("find")||"");
  const [filter,setFilter] = useState("");
  const [sort,setSort]=useState(()=>{
    try{return preference("siteOrder")||"recent"}catch{return "recent"}
  });
  const records = new Map(groupBy(data.posts, p=>p.site));
  const meta = new Map(data.meta?.map(item=>[item.title,item]));
  const groups = siteNames(data).sort((a,b)=>{
    if(sort==="name")return a.localeCompare(b,"ko",{numeric:true});
    if(sort==="count")return (records.get(b)?.length??0)-(records.get(a)?.length??0);
    return Number(!!meta.get(b)?.favorite)-Number(!!meta.get(a)?.favorite) ||
      (records.get(b)?.[0]?.date??"").localeCompare(records.get(a)?.[0]?.date??"");
  });
  const found = groups.filter(name=>contains(name,query) && (!filter || (filter==="즐겨찾기" ? meta.get(name)?.favorite : (meta.get(name)?.status||"정상")===filter)));
  return <>
    <div className="briefTitle"><h1>현장 <small>{groups.length}곳</small></h1>
      {!browserMode && <Action className="action primary newSite" action={(data.webFeatures??0)>=4?"registerSite":"manageSites"}><Icon name="add"/>현장 등록</Action>}
    </div>
    {!!groups.length && <Search label="현장 이름 검색" value={query} onChange={setQuery}/>}
    {!!groups.length && <div className="siteFilters">
      {!browserMode && <select aria-label="현장 상태 필터" value={filter} onChange={e=>setFilter(e.target.value)}>
        <option value="">전체 현장</option>
        {["즐겨찾기","정상","점검 예정","보수 필요","완료"].map(value=><option key={value}>{value}</option>)}
      </select>}
      <select aria-label="현장 정렬" value={sort} onChange={e=>{
        setSort(e.target.value);
        try{setPreference("siteOrder",e.target.value)}catch{}
      }}>
        <option value="recent">{browserMode?"최근 기록순":"즐겨찾기·최신순"}</option>
        <option value="name">이름순</option><option value="count">기록 많은 순</option>
      </select>
    </div>}
    <div className="siteCount row">
      <span role="status">{query || filter ? "검색 결과 "+found.length+"곳" : "현장 선택"}</span>
      {query || filter ? !!found.length && <span className="filterFeedback">
        <button className="link" onClick={()=>{setFilter("");setQuery("")}}>조건 초기화</button>
      </span> : !browserMode && <Action action="calendar" className="link"><Icon name="date"/>점검 달력</Action>}
    </div>
    <section className="siteCollection" aria-label="현장 목록">
      {found.map(site=>{
        const items=records.get(site)??[];
        const info=meta.get(site);
        const next=!browserMode && data.schedule?.find(entry=>entry.site===site);
        const url="#records?site="+encodeURIComponent(site);
        return <article className="siteChoice" key={site}>
          <a className="siteEntry item" href={openSite?url:href("select",{site})} aria-current={site===data.site||undefined}
            onClick={event=>{
              if(openSite){event.preventDefault();openSite(site)}
              else if(site===data.site){event.preventDefault();location.hash="home"}
            }}>
            {items[0] && !items[0].csvRow ? <Photo post={items[0]} decorative/> : <span className="photoFallback"><Icon name="sites"/></span>}
            <span>{site===data.site && <small className="currentSite">현재 현장</small>}<b>{site || "현장 미지정"}</b><small>{[info?.favorite && "즐겨찾기",info?.status,items.length+"건",items[0]&&recordDay(items[0])].filter(Boolean).join(" · ")}</small></span>
            <Icon name={site===data.site?"check":"right"}/>
          </a>
          {next && <Action action="calendar" className="siteNext"><Icon name="date"/>{next.date} · {next.note||"점검"}</Action>}
          <div className="siteOptions">
            {!!items.length && <a href={url} onClick={openSite ? e=>{e.preventDefault();openSite(site,true)} : undefined}><Icon name="records"/>기록 보기</a>}
            {!browserMode && site && (data.webFeatures??0)>=4 && <Action action="compose" args={{site}}><Icon name="camera"/>기록 작성</Action>}
            {compose && <button className="writeSite" onClick={()=>compose(site)}><Icon name="camera"/>기록 작성</button>}
            {editSite && <button className="editSite" onClick={()=>editSite(site)}><Icon name="edit"/>이름 변경</button>}
            {!browserMode && <a href={href("site",{site},(data.webFeatures??0)>=2)}><Icon name="settings"/>현장 관리</a>}
          </div>
        </article>;
      })}
    </section>
    {!found.length && <div className="empty" role="status">
      {groups.length ? <>검색 조건에 맞는 현장이 없습니다.<br/><button className="link" onClick={()=>{setFilter("");setQuery("")}}>조건 초기화</button></> :
        <>아직 등록된 현장이 없습니다.{browserMode && <><br/><a className="link" href="#home">홈에서 기록 시작하기</a></>}</>}
    </div>}
  </>;
}
function localDay(delta: number) {
  const date = new Date();
  date.setDate(date.getDate() + delta);
  return [date.getFullYear(), String(date.getMonth() + 1).padStart(2, "0"), String(date.getDate()).padStart(2, "0")].join("-");
}

function recordDay(post: Post) {
  return post.date.split(/[ T]/)[0].replace(/[./]/g, "-");
}

function BrowserCsvExport({ data, currentSite, results }: { data: Data; currentSite: string; results?: Post[] }) {
  const dialog = useRef<HTMLDialogElement>(null);
  const [site, setSite] = useState("");
  const [filtered,setFiltered]=useState(false);
  const records = filtered && results ? results : site ? data.posts.filter(post => post.site === site) : data.posts;
  const sites = [...new Set(data.posts.map(post => post.site))];
  function download() {
    if (!records.length) return;
    if (data.csvColumns) {
      downloadSiteboardCsv(data.csvColumns, records.map(post => post.csvRow!), site);
    } else {
      const extra = [...new Set(records.flatMap(post => Object.keys(post.exportFields ?? {})))];
      downloadSiteboardCsv(
        ["ID", "현장명", "작업 내용", "상세 위치 기록", "메모", ...extra, "위치(GPS)", "등록일", "마지막 수정일", "원본파일명"],
        records.map(post => [String(post.id), post.site, post.description ?? post.caption, post.location, post.memo ?? "",
          ...extra.map(field => post.exportFields?.[field] ?? ""), "", post.date,
          post.csvDetails?.find(([name]) => name === "마지막 수정일")?.[1] ?? "",
          post.csvDetails?.find(([name]) => name === "원본파일명")?.[1] ?? ""]),
        site,
      );
    }
    dialog.current?.close();
  }
  return <>
    <button type="button" className="link csvDownload" disabled={!data.posts.length} onClick={() => {
      setFiltered(!!results);
      setSite(sites.includes(currentSite) ? currentSite : "");
      dialog.current?.showModal();
    }}><Icon name="csv" />CSV 내보내기</button>
    <dialog ref={dialog} className="siteDialog csvExportDialog" aria-labelledby="csv-export-title">
      <div className="row"><h2 id="csv-export-title">기록 CSV 내보내기</h2><button className="link" onClick={() => dialog.current?.close()}>닫기</button></div>
      {results && <div className="exportScope" role="group" aria-label="내보낼 범위">
        <button aria-pressed={filtered} onClick={()=>setFiltered(true)}>검색 결과 {results.length}건</button>
        <button aria-pressed={!filtered} onClick={()=>setFiltered(false)}>현장별 전체</button>
      </div>}
      {(!filtered || !results) && <label className="csvColumns">내보낼 현장
        <select value={site} onChange={event => setSite(event.target.value)}>
          <option value="">전체 현장</option>{sites.map(name => <option key={name}>{name}</option>)}
        </select>
      </label>}
      <p role="status">{records.length}건 · {filtered && results ? "검색 조건에 맞는 기록만 저장합니다." : "선택한 범위의 전체 기록"}</p>
      <button type="button" className="action primary registerSite" onClick={download} disabled={!records.length}>CSV 다운로드</button>
    </dialog>
  </>;
}

// Keep report text in text nodes. Never interpolate imported fields into HTML.
function PrintSheet({posts,count}:{posts:Post[];count:number}) {
  const [status,message] = useState("");
  const [busy,pending] = useState(false);
  const controller = useRef<AbortController | null>(null);
  useEffect(()=>{
    message("");
    return ()=>controller.current?.abort();
  },[posts.map(p=>p.id).join(","), count]);
  async function print(){
    controller.current?.abort();
    const signal = (controller.current = new AbortController()).signal;
    const frame = document.createElement("iframe");
    frame.title="사진대지 인쇄";
    frame.style.cssText="position:fixed;left:-120vw;top:0;width:210mm;height:297mm;border:0";
    const urls:string[]=[];
    const cleanup=()=>{frame.remove();urls.forEach(url=>URL.revokeObjectURL(url))};
    signal.addEventListener("abort",cleanup,{once:true});
    document.body.append(frame);
    pending(true);
    try {
      const doc = frame.contentDocument!;
      const add = (parent:Element,tag:string,value="")=>{
        const el=doc.createElement(tag);el.textContent=value;parent.append(el);return el;
      };
      add(doc.head,"style",`
        @font-face{font-family:Pretendard;src:url("./PretendardVariable.woff2")}
        @page{size:A4;margin:12mm}
        body{margin:0;font:11pt Pretendard,sans-serif}
        article{break-before:page}article:first-child{break-before:auto}
        h1{font-size:17pt;margin:0 0 5mm;padding-bottom:3mm;border-bottom:2px solid}
        section{display:grid;grid-template-columns:repeat(${count/2},1fr);gap:4mm}
        figure{margin:0;border:1px solid #bbc4d4;padding:3mm;min-width:0;break-inside:avoid}
        img{width:100%;height:90mm;object-fit:contain}
        p{margin:2mm 0 0;overflow-wrap:anywhere}
      `);
      let grid:HTMLElement;
      for(const [i,p] of posts.entries()){
        message("사진 준비 중 "+(i+1)+" / "+posts.length);
        if(i%count===0){
          const page=add(doc.body,"article");
          add(page,"h1","공사 사진대지　"+(1+i/count)+" / "+Math.ceil(posts.length/count));
          grid=add(page,"section");
        }
        const box=add(grid!,"figure");
        const image=add(box,"img") as HTMLImageElement;
        if(p.loadPhoto){
          const blob=await p.loadPhoto(signal);
          signal.throwIfAborted();
          image.src=URL.createObjectURL(blob);urls.push(image.src);
        }else if(p.fromDrive) throw Error();
        else image.src=new URL(p.id===1?"preview-site.jpg":"preview-"+p.id+".jpg",location.href).href;
        await image.decode();
        signal.throwIfAborted();
        add(box,"p",p.site+" · "+recordDay(p));
        add(box,"p",[recordTitle(p),p.location].filter(Boolean).join(" · "));
      }
      await doc.fonts.ready;
      signal.throwIfAborted();
      frame.contentWindow!.addEventListener("afterprint",cleanup,{once:true});
      frame.contentWindow!.print();
      message("");
    }catch{
      cleanup();
      message(signal.aborted?"":"사진을 불러오지 못했습니다. 연결과 원본을 확인해 주세요.");
    }finally{pending(false)}
  }
  return <button className="action primary createPdf" type="button" disabled={!posts.length}
    onClick={()=>busy ? controller.current?.abort() : void print()} aria-live="polite">
    {status || "인쇄 / PDF"}{busy && " · 취소"}
  </button>;
}

function filterPosts(posts:Post[], params:URLSearchParams) {
  const [scope,period,from,until,query] = ["site","period","from","until","q"].map(key=>params.get(key)||"");
  const start = period === "custom" ? from : period ? localDay(period === "week" ? -6 : 0) : "";
  const end = period === "custom" ? until : period ? localDay(0) : "";
  const fields = (p: Post) => [p.site,p.caption,p.location,p.description,p.memo,p.date,...(p.fields ?? [])].filter((v): v is string => !!v);
  const words=query.trim().split(/\s+/).filter(Boolean);
  const matches=posts.filter(p => {
    const date = recordDay(p);
    return (!scope || scope === p.site) && (!start || date >= start) && (!end || date <= end)
      && (!words.length || words.every(word => fields(p).some(value => contains(value,word))));
  });
  return params.get("order")==="asc" ? matches.reverse() : matches;
}

type SheetDraft={ids:number[];perPage:number;filters?:string;manual?:boolean};
function Records({
  draft,
  params,
  update,
  data,
  fieldRef,
  csv = false,
  readOnly = false,
}: {
  data: Data;
  csv?: boolean;
  readOnly?: boolean;
  params: URLSearchParams;
  update: (key: string, value: string) => void;
  fieldRef: React.Ref<HTMLInputElement>;
  draft:SheetDraft;
}) {
  const [compact,setCompact] = useState(()=>{
    try { return preference("layout")==="list" } catch { return false }
  });
  const scope = params.get("site") || "";
  const period = params.get("period") || "";
  const from = params.get("from") || "";
  const until = params.get("until") || "";
  const query = params.get("q") || "";
  const exactExport = (!readOnly || (browserMode && !csv)) && (data.webFeatures ?? 0) >= 6;
  const [selecting, setSelecting] = useState(() => (params.get("select") === "pdf" || draft.ids.length>0) && exactExport);
  const [managing,setManaging] = useState(false);
  const [selectedIds, setSelectedIds] = useState<number[]>(()=>draft.ids);
  const [perPage, setPerPage] = useState(draft.perPage);
  const [manual,setManual]=useState(!!draft.manual);
  const [moved,announce]=useState("");
  const compare=useRef<HTMLDialogElement>(null);
  const [comparing,setComparing]=useState(false);
  const [overlay,setOverlay]=useState(false);
  const [divider,setDivider]=useState(50);
  useLayoutEffect(()=>{
    draft.ids=managing?[]:(manual?selectedIds:selected.map(p=>p.id));
    draft.perPage=perPage;
    draft.filters=params.toString();
    draft.manual=manual && !!draft.ids.length;
  },[draft,managing,selectedIds,perPage,params,manual]);
  const [sheet, setSheet] = useState(0);
  const review = useRef<HTMLDialogElement>(null);
  const tools = useRef<HTMLDialogElement>(null);
  const pdfDialog = useRef<HTMLDialogElement>(null);
  const selectedSet = new Set(selectedIds);
  const found = filterPosts(data.posts,params);
  const days=groupBy(found,recordDay);
  const ascending=params.get("order")==="asc";
  const invalidRange=period==="custom" && from && until && from>until;
  const selected = (managing ? found : data.posts).filter(post => selectedSet.has(post.id));
  if (manual && !managing) {
    const order=new Map(selectedIds.map((id,i)=>[id,i]));
    selected.sort((a,b)=>order.get(a.id)!-order.get(b.id)!);
  } else if (ascending && !managing) selected.reverse();
  useEffect(()=>{if(!selectedIds.length)setManual(false)},[selectedIds]);
  function movePhoto(i:number,offset:number){
    const ids=selected.map(post=>post.id);
    const to=i+offset;
    if(to<0 || to>=ids.length)return;
    [ids[i],ids[to]]=[ids[to],ids[i]];
    setSelectedIds(ids);setManual(true);setSheet(0);
    announce((i+1)+"번째 사진을 "+(to+1)+"번째로 옮겼습니다.");
  }
  const sheets = Math.ceil(selected.length / perPage);
  useEffect(()=>{if(selected.length!==2)compare.current?.close()},[selected.length]);
  useEffect(()=>{
    if (selectedIds.length && selected.length < selectedIds.length) {
      setSelectedIds(selected.map(post=>post.id));
      if (!selected.length) {
        review.current?.close();
        pdfDialog.current?.close();
        if (managing) {setSelecting(false);setManaging(false)}
      } else setSheet(value=>Math.min(value,sheets-1));
    }
  },[data.posts]);
  const selectedSites = new Set(selected.map(post => post.site));
  const createPdf = browserMode ? <PrintSheet posts={selected} count={perPage} /> : selected.length > 0
    ? <Action action="selectedPdf" args={{ids:selected.map(post => post.id).join(","), perPage}}
        className="action primary createPdf"><Icon name="pdf" />PDF 만들기</Action>
    : <button type="button" className="action primary createPdf" disabled>PDF 만들기</button>;
  const resetFilter = (key: string, value: string) => {
    if (managing) setSelectedIds([]);
    update(key, value);
  };
  const toggle = (id: number) => setSelectedIds(previous => previous.includes(id)
    ? previous.filter(existing => existing !== id)
    : previous.length < 200 ? [...previous, id] : previous);

  const allFound = found.every(p=>selectedSet.has(p.id));
  const visibleIds = new Set(found.map(post=>post.id));
  const hidden = selected.filter(p=>!visibleIds.has(p.id));
  const canSelectAll = hidden.length + found.length <= 200;
  const [expanded,setExpanded]=useState(!!period);
  const hasFilters=!!(scope || period || query.trim());
  const activeSite = scope || (found.some(post => post.site === data.site) ? data.site : found[0]?.site) || "";
  return (
    <>
      <div className={selecting ? "recordsTitle row selecting" : "recordsTitle row"}>
        <h1 tabIndex={-1}>{managing ? "일괄 관리" : selecting ? "사진대지" : "기록"}</h1>
        {browserMode && !selecting && <BrowserCsvExport data={data} currentSite={scope} results={query.trim() || period ? found : undefined} />}
        {exactExport && (selecting || found.length > 0) && <Button type="button" aria-pressed={selecting} leftSection={<Icon name={selecting ? "close" : "pdf"} />} onClick={() => {
          if (selecting && params.has("select")) update("select", "");
          setManaging(false);setSelecting(!selecting);
          setSelectedIds([]);
        }}>{selecting ? "선택 취소" : "사진대지"}</Button>}
        {!selecting && !browserMode && <button className="toolsTrigger" aria-label="기록 관리 메뉴" aria-haspopup="dialog" onClick={()=>tools.current?.showModal()}>관리</button>}
      </div>
      {!selecting && !browserMode && <dialog ref={tools} aria-label="기록 관리" className="siteDialog toolsSheet" onClick={event=>{
        if (event.target instanceof Element && event.target.closest("a,button")) tools.current?.close();
        if (event.target===event.currentTarget) {
          const box=event.currentTarget.getBoundingClientRect();
          if (event.clientY<box.top || event.clientY>box.bottom || event.clientX<box.left || event.clientX>box.right) tools.current?.close();
        }
      }}>
        <div className="row"><h2>기록 관리</h2><button className="link" aria-label="닫기"><Icon name="close"/></button></div>
        <nav className="toolsMenu" aria-label="기록 관리">
        {(data.webFeatures ?? 0) >= 8 && !siteNames(data).length &&
          <Action action="importPhoto"><Icon name="importPhoto" />사진 불러오기</Action>}
        {(data.webFeatures ?? 0) >= 9 &&
          <Action action="importSiteboardAlbum" args={{site:scope}}><Icon name="albumScan" />앨범 자동 등록</Action>}
        {(data.webFeatures??0)>=10 ? <button className="link" onClick={()=>{setManaging(true);setSelecting(true);setSelectedIds([])}}><Icon name="manageRecords" />일괄 관리</button>
          : <Action action="manageRecords"><Icon name="manageRecords" />일괄 관리</Action>}
        {(data.webFeatures ?? 0) >= 3 && <a href="#trash"><Icon name="delete" />휴지통</a>}
        {(data.webFeatures ?? 0) >= 7 && data.posts.length > 0 &&
            <Action action="csv" args={{site:scope}}><Icon name="csv" />CSV 내보내기</Action>}
      </nav></dialog>}
      <Paper component="section" className="recordSearch" aria-label="기록 검색">
        <div className="queryLine"><Search
          label="현장, 작업, 위치 검색"
          value={query}
          onChange={value => resetFilter("q",value)}
          fieldRef={fieldRef}
        />
          <button className="filterToggle" aria-controls="record-filters" aria-expanded={expanded} onClick={()=>setExpanded(!expanded)}>
            <Icon name="fields"/>필터{(scope || period) && <b>{Number(!!scope)+Number(!!period)}</b>}
          </button>
        </div>
        <div className="searchFilters" hidden={!expanded} id="record-filters" aria-label="검색 조건"><label className="siteScope"><Icon name="sites"/><select aria-label="검색할 현장" value={scope} onChange={e=>resetFilter("site",e.target.value)}>
          <option value="">전체 현장</option>{siteNames(data).map(name=><option key={name}>{name}</option>)}</select></label>
          <div className="periodGroup" role="group" aria-label="등록 기간">
            {[["","전체"],["today","오늘"],["week","최근 7일"],["custom","직접 선택"]].map(([value,label])=>
              <UnstyledButton key={value} aria-pressed={period===value} onClick={()=>resetFilter("period",value)}>{label}</UnstyledButton>)}
          </div>
          {period === "custom" && <><label>시작일<input type="date" value={from} max={until} onChange={e=>resetFilter("from",e.target.value)} /></label>
            <label>종료일<input type="date" value={until} min={from} onChange={e=>resetFilter("until",e.target.value)} /></label></>}
        </div>
      </Paper>
      {(query || scope || period) && <div className="activeFilters" aria-label="적용한 검색 조건">
        <button onClick={()=>resetFilter("clear","")}><Icon name="close"/>조건 초기화</button>
        {!expanded && scope && <button onClick={() => resetFilter("site", "")} aria-label={scope + " 필터 해제"}>{scope} <Icon name="close" /></button>}
        {!expanded && period && <button onClick={() => resetFilter("period", "")} aria-label="기간 필터 해제">
          {period === "today" ? "오늘" : period === "week" ? "최근 7일" : [from, until].filter(Boolean).join(" ~ ") || "기간 선택"} <Icon name="close" />
        </button>}
      </div>}
      {selecting && !managing && selected.length>0 && (data.webFeatures??0)>=11 && !browserMode &&
        <Action action="studio" className="link" args={{ids:selected.map(p=>p.id).join(",")}}>선택 사진 편집 및 문서 출력</Action>}
      {selecting && !selected.length && <p className="selectionHint">{managing?"휴지통으로 옮길 기록을 선택하세요.":"사진을 골라 대지를 만들거나 두 장을 선택해 비교하세요."}</p>}
      {selecting && !managing && selected.length>0 && <button type="button" className="selectionReview" aria-haspopup="dialog" onClick={()=>{announce("");review.current?.showModal();review.current?.scrollTo(0,0)}}>
        <Icon name="gallery"/><span>선택 사진 확인 및 순서 · {selected.length}장{hidden.length>0 && <small>현재 검색 결과 밖의 사진 {hidden.length}장 포함</small>}</span><Icon name="right"/>
      </button>}
      {selecting && !managing && selected.length===2 && <button className="pairAction" aria-haspopup="dialog" onClick={()=>{
        setComparing(true);setOverlay(false);setDivider(50);compare.current?.showModal();
      }}><Icon name="gallery"/>두 사진 비교하기<Icon name="right"/></button>}
      {days.length>1 && <div className="dateOrder" role="group" aria-label="등록일 정렬">
        {[["","최신순"],["asc","오래된순"]].map(([order,label])=><button key={label} aria-pressed={ascending===!!order}
          onClick={()=>update("order",order)}>{label}</button>)}
        <small>등록일 {days.length}개</small>
      </div>}
      <div className="row resultsHeader">
        <small className="count" role="status">{(query.trim() || scope || period) ? "검색 결과" : "전체 기록"} {found.length}건</small>
        {days.length>1 && <select className="jumpDate" value="" aria-label="등록일로 이동" onChange={event=>{
          const target=document.getElementById("records-day-"+event.currentTarget.value);
          target?.focus({preventScroll:true});
          target?.scrollIntoView({block:"start"});
        }}>
          <option value="" disabled>날짜 이동</option>
          {days.map(([date,items],i)=><option key={date} value={i}>{date} · {items.length}건</option>)}
        </select>}
        {!csv && !selecting && <UnstyledButton className="layoutToggle" type="button" aria-label={compact?"사진 보기":"목록 보기"} onClick={()=>{
          setCompact(!compact);
          try {setPreference("layout",compact?"grid":"list")} catch {}
        }}><Icon name={compact?"manageRecords":"records"}/>{compact?"사진 보기":"목록 보기"}</UnstyledButton>}
        {!selecting && !browserMode && !readOnly && (!exactExport || scope) && activeSite && data.posts.some(post => post.site === activeSite) &&
          <Action action="projectPdf" args={{site:activeSite}} className="link"><Icon name="pdf" />{scope ? "현장 PDF" : activeSite + " PDF"}</Action>}
        {selecting && found.length>0 && (canSelectAll ?
          <button type="button" className="link" onClick={() => setSelectedIds([
            ...hidden.map(post=>post.id), ...(allFound ? [] : found.map(post=>post.id))
          ])}>{hasFilters?"결과":"전체"} {allFound?"해제":"선택"}</button> : <small>최대 200장까지 선택 가능</small>)}
      </div>
      {days.map(([day, items],dayIndex) => {
        const count=items.reduce((n,post)=>n+Number(selectedSet.has(post.id)),0);
        const complete=count===items.length;
        const withinLimit=selected.length+items.length-count<=200;
        return <section className="galleryDay" key={day}>
        <div className="dayActions">
          <h2 tabIndex={-1} id={"records-day-"+dayIndex}><Icon name="date" />{day} <small>{selecting && count>0 ? count+"/" : ""}{items.length}{csv ? "건" : "장"}</small></h2>
          {exactExport && items.length<=200 &&
            <button className="link" type="button" disabled={!withinLimit}
              aria-label={day+" 사진 "+items.length+"장 "+(complete?"선택 해제":"선택")}
              onClick={()=>{
                const ids=new Set(selectedIds);
                for (const item of items) {
                  if(complete)ids.delete(item.id);
                  else ids.add(item.id);
                }
                setSelectedIds([...ids]);
                setSelecting(true);
              }}>
              {complete?"이날 해제":withinLimit?"이날 선택":"최대 200장"}
            </button>}
        </div>
        <div className={csv ? "csvRecords" : compact && !selecting ? "compactResults" : "grid photoResults"}>{items.map(post => {
          const content = <>{!csv && <Photo post={post} decorative />}<RecordCaption post={post} detail={scope ? undefined : post.site} /></>;
          return selecting
            ? <button type="button" key={post.id} className="tile selectTile" aria-pressed={selectedSet.has(post.id)}
                disabled={selectedIds.length >= 200 && !selectedSet.has(post.id)} onClick={() => toggle(post.id)}>
                {content}<span className="photoCheck" aria-hidden="true">{selectedSet.has(post.id) && <Icon name="check" />}</span>
              </button>
            : <Action key={post.id} action="detail" args={{id:post.id}} className={csv ? "item" : "tile"}>{content}{csv && <Icon name="right" />}</Action>;
        })}</div>
      </section>})}
      {found.length>6 && <button className="browseAll" onClick={()=>{
        const heading=document.querySelector<HTMLElement>(".recordsTitle h1");
        heading?.focus({preventScroll:true});
        window.scrollTo(0,0);
      }}><Icon name="up"/>검색 조건으로 돌아가기</button>}
      {!found.length && <Empty>{invalidRange ? "종료일을 시작일과 같거나 이후로 선택하세요." : data.posts.length ? "검색 조건에 맞는 기록이 없습니다." : "등록한 기록이 여기에 표시됩니다."}</Empty>}
      {selecting && <div className="dock selectionDock">
        <span role="status">{selected.length}장 선택{selected.length===200 && " (최대)"}{!managing && hidden.length>0 && <small>결과 밖 {hidden.length}장</small>}</span>
        {managing ? selected.length ? <Action action="trashRecords" className="action dangerAction" args={{ids:selected.map(p=>p.id).join(",")}}>휴지통으로 이동</Action>
          : <small>이동할 기록을 선택하세요</small> : <><button type="button" aria-haspopup="dialog" className="previewPdf" disabled={!selected.length} onClick={() => {setSheet(0);pdfDialog.current?.showModal()}}>미리보기</button>
        {createPdf}</>}
      </div>}
      <dialog ref={compare} onClose={()=>setComparing(false)} className="siteDialog compare" aria-label="두 사진 비교">
        <div className="row"><h2>사진 비교</h2><button className="link" aria-label="비교 닫기" onClick={()=>compare.current?.close()}><Icon name="close"/></button></div>
        {comparing && selected.length===2 && <><button className="compareMode" aria-pressed={overlay} onClick={()=>setOverlay(!overlay)}>{overlay?"나란히 보기":"겹쳐 보기"}</button>
        <div className={overlay?"pictures overlay":"pictures"}>
          {selected.map((post,i)=><figure key={post.id} style={overlay && i?{clipPath:"inset(0 0 0 "+divider+"%)"}:undefined}>
            <Photo post={post} hero/>
            {!overlay && <figcaption>{recordDay(post)} · {recordTitle(post)}</figcaption>}
          </figure>)}
          {overlay && <i style={{left:divider+"%"}}/>}
        </div>
        {overlay && <><input type="range" min={0} max={100} value={divider} aria-label="비교 경계 위치" onChange={e=>setDivider(+e.currentTarget.value)}/>
          {selected.map((post,i)=><p key={post.id}>{i?"오른쪽":"왼쪽"} · {recordDay(post)} · {recordTitle(post)}</p>)}</>}
        </>}
      </dialog>
      <dialog ref={review} className="siteDialog reviewDialog" aria-labelledby="review-title">
        <div className="row"><h2 id="review-title">선택 사진 {selected.length}장</h2><button className="link" onClick={()=>review.current?.close()}>닫기</button></div>
        <div className="reviewSort">
          <button aria-pressed={!manual} onClick={()=>{setManual(false);announce("목록 순서로 정렬했습니다.")}}>목록 순서</button>
          <button className="clearPhotos" onClick={()=>{setSelectedIds([]);review.current?.close()}}>선택 모두 해제</button>
        </div>
        <small role="status">{moved||"화살표로 사진대지에 넣을 순서를 바꾸세요."}</small>
        {selected.map((post,i)=><div className="reviewPhoto" key={post.id}>
          <Photo post={post} decorative/>
          <RecordCaption post={post} detail={post.site+" · "+recordDay(post)}/>
          <div className="movePhoto">
            <b>{i+1}</b>
            {[-1,1].map(offset=><button key={offset} disabled={!selected[i+offset]}
              aria-label={(i+1)+"번째 사진 "+(offset<0?"앞으로":"뒤로")} onClick={()=>movePhoto(i,offset)}>
              <Icon name={offset<0?"up":"down"}/></button>)}
            <button className="item" aria-label={(i+1)+"번째 사진 선택 해제"} onClick={()=>{
              toggle(post.id);announce("사진 선택을 해제했습니다.");
              if (selected.length===1) review.current?.close();
            }}><Icon name="close"/></button>
          </div>
        </div>)}
      </dialog>
      <dialog ref={pdfDialog} className="siteDialog pdfDialog" aria-labelledby="pdf-preview-title">
        <div className="row"><h2 id="pdf-preview-title">사진대지</h2><button className="link" onClick={() => pdfDialog.current?.close()}>닫기</button></div>
        <div className="row pdfOptions"><span>선택 {selected.length}장</span><div role="group" aria-label="페이지당 사진 수">
          {[2, 4].map(count => <button type="button" key={count} aria-pressed={perPage === count} onClick={() => {setSheet(0);setPerPage(count)}}>{count}장</button>)}
        </div></div>
        <section className="pdfSheet" aria-label="A4 배치 미리보기">
          <h3>공사 사진대지</h3>
          <span className="sheetSite">{selectedSites.size === 1 ? selected[0].site : "선택한 현장 기록"}</span>
          <div className={perPage === 4 ? "pdfGrid four" : "pdfGrid"}>{selected.slice(sheet*perPage, (sheet+1)*perPage).map(post => (
            <figure key={post.id}><Photo post={post} decorative /><figcaption>
              <b>{recordTitle(post)}</b>{selectedSites.size > 1 && <small>{post.site}</small>}<time className="datePart">{recordDay(post)}</time>
            </figcaption></figure>
          ))}</div>
        </section>
        <div className="sheetPager">
          <button disabled={sheet===0} aria-label="이전 페이지" onClick={()=>setSheet(sheet-1)}><Icon name="back"/></button>
          <span role="status">배치 미리보기 · {sheet+1} / {sheets}쪽</span>
          <button disabled={sheet+1>=sheets} aria-label="다음 페이지" onClick={()=>setSheet(sheet+1)}><Icon name="right"/></button>
        </div>
        {createPdf}
      </dialog>
    </>
  );
}
const settingsTitles: Partial<Record<string, string>> = {
  drive: "Google Drive 백업", trash: "사진 휴지통",
};
const formOptions = [
  ["입력 항목", "fields", "기록에 입력할 항목과 표시 순서", "fields"],
  ["템플릿", "templates", "자주 쓰는 작업 내용을 저장하고 불러오기", "templates"],
  ["워터마크", "watermark", "사진에 표시할 위치와 스타일", "watermark"],
] as const;

function Settings({ data, onPrivacy }: { data: Data; onPrivacy: (field: string, enabled: boolean) => void }) {
  const [query, setQuery] = useState("");
  const web = (data.webFeatures ?? 0) >= 2;
  const panel=new URLSearchParams(location.hash.split("?")[1]).get("panel");
  const categories=[
    ["양식","기록 양식","항목 · 템플릿 · 보드","fields"],
    ["백업","백업과 복원","Drive · 설정 복원","backup"],
    ["촬영","촬영과 개인정보",data.privacy?.gps_enabled?"위치 기록 켜짐":"위치 기록 꺼짐","camera"],
    ["점검","점검과 알림","점검 일정 · 달력 · 알림","calendar"],
    ["화면","화면과 글자",appearanceOptions[data.mode]?.label+" · "+(preference("size")||"100")+"%","appearance"],
    ["앱 정보","앱과 권한","버전 · 접근 권한","info"]
  ] as const;
  const category=browserMode?"":panel==="camera"?"촬영":panel==="display"?"화면":
    categories.find(([key])=>key===panel)?.[0]||"";
  const hub=!browserMode && !panel && !query.trim();
  const back=()=>{if(history.state?.settingsHub)history.back();else location.hash="settings"};
  const enter=(value:string)=>{
    location.hash="settings?panel="+encodeURIComponent(value);
    history.replaceState({settingsHub:true},"",location.href)
  };

  const matches = (terms: string) => (category+" "+query).trim().split(/\s+/).every(word=>contains(terms,word));
  const forms = browserMode ? [] : formOptions.filter(([label, action, sub]) =>
    (action !== "templates" || web) && matches(`기록 양식 ${label} ${sub}`));
  const showMode = web && matches("화면 모드 테마 라이트 다크 시스템 자동 글자 글씨 크기 확대");
  const [size,resize]=useState(()=>preference("size")||"100");
  const [temporary,notifyTemporary]=useState(false);
  const showPrivacy = !browserMode && matches("촬영 및 개인정보 GPS 위치 흐림 얼굴 보호 카메라");
  const showAlerts = !browserMode && web && matches("알림 설정 기록 점검");
  const showDrive = matches("백업 복원 Google Drive 구글 드라이브 계정 로그인 연결");
  const showBackup = !browserMode && matches("백업 복원 설정 입력 항목 저장");
  const showSchedules = !browserMode && matches("점검 일정 관리 캘린더 달력 알림");
  const showInfo = !browserMode && matches("앱 정보 설치 버전 권한");
  return <>
    <div className="settingsIntro">
      {panel && !browserMode ? <div className="panelTitle">
        <button aria-label="설정으로 돌아가기" onClick={back}><Icon name="back"/></button>
        <h1>{categories.find(([key])=>key===category)?.[1]||"전체 설정"}</h1>
      </div> : <h1>설정</h1>}
      {!browserMode && !panel && <Search label="설정 항목 검색" value={query} onChange={setQuery}/>}
    </div>
    {hub ? <nav className="settingsHub" aria-label="설정 분류">
      {categories.map(([key,title,description,icon])=><button key={key} onClick={()=>key==="앱 정보"?location.assign(href("info")):enter(key)}>
        <Icon name={icon}/><span><b>{title}</b><small>{description}</small></span><Icon name="right"/>
      </button>)}
      <button className="seeAll" onClick={()=>enter("all")}>전체 설정 보기<Icon name="right"/></button>
    </nav> : <>
    {!!forms.length && <section className="settingsGroup">
      {!category && <h2>기록 양식</h2>}
      <Paper className="list" role="group" aria-label="기록 양식">
        {forms.map(([label,action,sub,icon]) =>
          <Row key={action} action={action} label={label} sub={sub} icon={icon}/>)}
      </Paper>
    </section>}
    {(showDrive || showBackup) && <section className="settingsGroup" data-group="데이터 관리">
      {!category && <h2>{browserMode ? "연결 및 저장 공간" : "백업 및 복원"}</h2>}
      <div className="list">
        {showDrive && <Row label="Google Drive" sub={browserMode ? "계정 연결 · 백업 기록 보기" : "계정 연결 · 사진과 기록"}
          action={browserMode ? "drive" : "cloud"} web={browserMode} icon="cloud" />}
        {showBackup && <Row label="설정 백업 및 복원" sub="양식과 앱 설정" action="backup" icon="backup" />}
      </div>
    </section>}
    {(showPrivacy || showAlerts) && <section className="settingsGroup" data-group="앱 환경">
      {category!=="촬영" && <h2>{showPrivacy && showAlerts ? "촬영 및 알림" : showPrivacy ? "촬영 및 개인정보" : "알림"}</h2>}
      <div className="list">
        {showPrivacy && (web ? <Privacy data={data} onChange={onPrivacy} /> : <Row label="촬영 및 개인정보" action="privacy" icon="privacy" />)}
        {showAlerts && <Row label="알림 설정" action="notifications" icon="notifications" />}
      </div>
    </section>}
    {showMode && <section className="settingsGroup">
      {!category && <h2>화면 모드</h2>}
      <Paper className="modeChoices" role="group" aria-label="화면 모드">
        {Object.entries(appearanceOptions).map(([mode, option]) =>
          <a key={mode} href={href("saveTheme", { mode })} aria-current={data.mode === mode || undefined}>
            <Icon name={mode === "inspection" ? "light" : mode === "journal" ? "appearance" : "device"} />
            {option.label}
          </a>)}
      </Paper>
      {category && <p role="status">{appearanceOptions[data.mode]?.description}</p>}
      <h2 className="sizeTitle">글자 크기</h2>
      <div className="sizePicker" role="group" aria-label="글자 크기">
        {["100","115","130"].map((n,i)=><button key={n} aria-pressed={size===n} onClick={()=>{
          notifyTemporary(!setPreference("size",n));resize(n);applyTextSize();
        }}>{["기본","크게","더 크게"][i]}</button>)}
      </div>
      {temporary && <small role="status">이번 실행에만 적용됩니다.</small>}
    </section>}
    {showSchedules && <section className="settingsGroup"><h2>점검 관리</h2>
      <div className="list"><Row action="schedule" label="점검 일정" icon="date"/><Row action="calendar" label="점검 달력" icon="calendar"/></div>
    </section>}
    {showInfo && <section className="settingsGroup"><h2>앱 관리</h2><div className="list"><Row label="앱 정보 및 권한" icon="info" action="info" /></div></section>}
    {!forms.length && !showMode && !showPrivacy && !showAlerts && !showDrive && !showBackup && !showSchedules && !showInfo &&
      <Empty>일치하는 설정이 없습니다.</Empty>}
    </>}
  </>;
}
function Trash({items}:{items:NonNullable<Data["trash"]>}) {
  const [query,setQuery]=useState("");
  const results=items.filter(post=>query.trim().split(/\s+/).every(word=>contains([post.site,post.caption,post.date].join(" "),word)));
  return <>
    <Search label="휴지통에서 현장, 작업, 날짜 검색" value={query} onChange={setQuery}/>
    <p role="status">{results.length}건 · 복구한 기록은 원래 현장에 표시됩니다.</p>
    <div className="settingOptions trashList">{results.map(post => <div key={post.id} className="restoreRow">
      <span><b>{post.caption}</b><small>{post.site} · {post.date}</small></span>
      <a className="action" href={href("restoreRecord", {id:post.id})} aria-label={post.site+" "+post.caption+" 복구"}>복구</a>
    </div>)}</div>
  </>;
}
function Project({ data, site }: { data: Data; site: string }) {
  const posts = data.posts.filter((p) => p.site === site);
  const meta = data.meta?.find((p) => p.title === site) ?? {
    status: "정상",
    favorite: false,
    reminderHour: 18,
  };
  const [hour, setHour] = useState(meta.reminderHour);
  return (
    <>
      <section className="projectOverview">
        <h1>{site || "현장 기록"}</h1>
        <p>{posts.length}건의 기록 · {meta.status}</p>
        <div className="projectLinks">
          {(data.webFeatures??0)>=4 && <Action action="compose" args={{site}}><Icon name="camera"/>기록 작성</Action>}
          {!!posts.length && <a href={`#records?site=${encodeURIComponent(site)}`}>기록 보기</a>}
          {!!posts.length && (data.webFeatures??0)>=6 && <a href={`#records?site=${encodeURIComponent(site)}&select=pdf`}>사진대지</a>}
        </div>
      </section>
      <details className="picker projectSettings" open>
        <summary><Icon name="settings" />현장 설정<Icon name="down" /></summary>
        <div className="siteTools">
          {(data.webFeatures ?? 0) >= 4 && <Action action="renameSite" args={{site}}><Icon name="edit" />이름 수정</Action>}
          <Action action="projectOption" args={{site,field:"favorite",value:!meta.favorite}}>
            {meta.favorite ? "즐겨찾기 해제" : "즐겨찾기 추가"}
          </Action>
        </div>
        <h2>현장 상태</h2>
        <div className="choices" aria-label="현장 상태">
          {["정상", "점검 예정", "보수 필요", "완료"].map((value) => (
            <a
              key={value}
              className={value === meta.status ? "action selected" : "action"}
              aria-current={value === meta.status || undefined}
              href={href("projectOption", { site, field: "status", value })}
            >
              {value}
            </a>
          ))}
        </div>
        <h2>알림 시간</h2>
        <div className="reminderEditor">
        <select
          aria-label="알림 시간"
          value={hour}
          onChange={(e) => setHour(Number(e.currentTarget.value))}
        >
          {Array.from({ length: 24 }, (_, i) => (
            <option key={i} value={i}>
              {i}시
            </option>
          ))}
        </select>
        <Action
          action="projectOption"
          args={{ site, field: "hour", value: hour }}
        >
          알림 시간 저장
        </Action>
        </div>
        {data.webFeatures === 3 && <Action action="trashSite" args={{site}} className="dangerAction">현장 삭제</Action>}
        {(data.webFeatures ?? 0) >= 4 && <Action action="trashSite" args={{site}} className="action dangerAction removeSite"><Icon name="delete"/>현장 삭제</Action>}
      </details>
    </>
  );
}
function Privacy({ data, onChange }: { data: Data; onChange: (field: string, enabled: boolean) => void }) {
  return (
    <div className="privacyOptions" role="group" aria-label="촬영 설정">
      {[
        [
          "gps_enabled",
          "촬영 위치 기록",
          "촬영 시 GPS 위치 기록",
        ],
        [
          "privacy_blur_mode",
          "개인정보 흐림 처리",
          "사진 속 얼굴과 개인정보 보호",
        ],
      ].map(([field, label, detail]) => {
        const enabled = Boolean(data.privacy?.[field]);
        return (
          <Switch key={field} role="switch" className="privacySwitch" label={label} description={detail}
            size="md" labelPosition="left" checked={enabled}
            onChange={event => onChange(field, event.currentTarget.checked)} />
        );
      })}
    </div>
  );
}
declare global {
  interface Window {
    reloadWorkspace?: () => Promise<void>;
  }
}
const browserMode = __BROWSER__;
const previewData: Data = {
  posts: [
    {id: 1, site: "성수 현장", caption: "콘크리트 골조 시공 확인", date: "2026-12-01", location: "지상 3층"},
    ...["기둥 간격 확인","바닥 철근 결속","계단실 마감","천장 배관 점검"].map((caption,index) => ({
      id: index+2, site: "성수 현장", caption, date: "2026-11-30", location: "지상 2층"
    })),
  ],
  schedule: [{id: 1, site: "성수 현장", note: "골조 점검", date: "2026-12-04"}],
  meta: [{title:"마포 현장",status:"정상",favorite:false,reminderHour:18}],
  site: "성수 현장",
  mode: "notebook",
  webFeatures: 6,
  privacy: {},
};

function Workspace() {
  useKeyboardVisibility();
  const device = __BROWSER__ ? useDeviceRecords() : undefined;
  const [demo,setDemo] = useState(false);
  const [homeQuery,setHomeQuery]=useState("");
  const [hash, setHash] = useState(location.hash);
  const [data, setData] = useState<Data | undefined>(() => {
    if (!browserMode) return;
    try {
      const mode = localStorage.getItem("siteboard.mode") as AppearanceKey;
      if (Object.prototype.hasOwnProperty.call(appearanceOptions,mode)) return {...previewData, mode};
    } catch {}
    return previewData;
  });
  const [csvFile, setCsvFile] = useState<ReturnType<typeof readSiteboardCsv>>();
  const [showFiles, setShowFiles] = useState(false);
  const [csvError, setCsvError] = useState("");
  const [csvRecords, setCsvRecords] = useState<Post[]>();
  const [csvColumns, setCsvColumns] = useState<string[]>();
  const [driveBackup, setDriveBackup] = useState<string>();
  const [importSite, setImportSite] = useState("");
  const [deviceSite,setDeviceSite]=useState(()=>{
    if (__BROWSER__) try{return localStorage.getItem("siteboard.device.site")||""}catch{}
    return "";
  });
  function chooseSite(name:string){
    if(!local){setImportSite(name);return}
    setDeviceSite(name);
    try{localStorage.setItem("siteboard.device.site",name)}catch{}
  }
  const [csvFilters, setCsvFilters] = useState(new URLSearchParams());
  const [appMessage, setAppMessage] = useState(false);
  const [error, setError] = useState(false);
  const sequence = useRef(0),
    lastPayload = useRef("");
  const searchRef = useRef<HTMLInputElement>(null);
  const [name, params] = hash.slice(1).split("?");
  // Installed clients can reopen older settings URLs.
  const route = ["tools", "recordForm", "appearance", "privacy"].includes(name) ? "settings" :
    Object.prototype.hasOwnProperty.call(routes, name) ||
    subpages.includes(name)
      ? name
      : browserMode && name === "preview-record" ? name : "home";
  const [awaitingDrive, setAwaitingDrive] = useState(() => __BROWSER__ && !!resumeDriveView());
  const local = !!device && !demo && !csvRecords && !awaitingDrive;
  const searchParams = (csvRecords || local) ? csvFilters : new URLSearchParams(params);
  const source = local ? device?.posts : csvRecords;
  const draftSource=local?"device":csvRecords??(demo?"demo":"app");
  const sheetDraft=useMemo<SheetDraft>(()=>({ids:[],perPage:2}),[draftSource]);
  const preferredSite=local?deviceSite:importSite;
  const displayedData = data && source ? {...data, posts:source, meta:[], site:source.some(p=>p.site===preferredSite)?preferredSite:source[0]?.site||"",csvColumns:local?undefined:csvColumns} : data;
  const site = searchParams.get("site") ?? "";
  const updateFilters = (key: string, value: string) => {
    const next = new URLSearchParams(searchParams);
    if (key==="clear") ["site","q","period","from","until","order"].forEach(k=>next.delete(k));
    else if (value) next.set(key,value); else next.delete(key);
    if (source) {
      next.delete("focus");
      setCsvFilters(next);
      return;
    }
    history.replaceState(null,"", "#records?" + next.toString());
    setHash(location.hash);
  };
  const [importVersion,setImportVersion]=useState(0);
  const lastSite = useRef(data?.site);
  useEffect(()=>{
    if (!data) return;
    if (!browserMode && route==="sites" && lastSite.current!==undefined && data.site!==lastSite.current) location.hash="home";
    lastSite.current=data.site;
  },[data,route]);
  const parentTab: Record<string, string> = {
    "preview-record": "records",
    trash: browserMode?"settings":"records",
    site: "sites",
    drive: "settings",
  };
  const activeTab = parentTab[route] ?? route;
  const firstVisit = local && route==="home" && !device?.posts.length;
  const settingsTitle = settingsTitles[route];
  const go = (to: string) => {
    location.hash = to;
  };
  useEffect(()=>{setHomeQuery("")},[local,demo,driveBackup,importVersion]);
  const [driveNotice, setDriveNotice] = useState("");
  const refreshRequest = useRef<AbortController | null>(null);
  function clearDrive() {
    refreshRequest.current?.abort();
    setAwaitingDrive(false);
    setDriveView(false);
    setDriveBackup(undefined);
    setDriveNotice("");
  }
  function showDrive(result: DriveImportResult, mode: "open" | "cache" | "refresh" = "open") {
    const {backup,records} = result;
    setAwaitingDrive(false);
    const retained = mode === "cache" || cacheDriveList(result);
    setDriveNotice(retained ? "" : "브라우저 저장 공간이 부족해 새로고침 시 목록을 다시 불러와야 해요.");
    const posts = records.map(post => ({ ...post, fromDrive:true }));
    posts.sort((a, b) => recordDay(b).localeCompare(recordDay(a)) || b.date.localeCompare(a.date));
    setCsvError("");
    setCsvFile(undefined);
    setDemo(false);
    setCsvColumns(undefined);
    setShowFiles(false);
    if (mode === "open") {
      setImportSite(posts[0]?.site || "");
      setCsvFilters(new URLSearchParams());
    }
    setImportVersion(n=>n+1);
    setCsvRecords(posts);
    setDriveBackup(backup.createdTime ? new Date(backup.createdTime).toLocaleString("ko-KR") : backup.name);
  }
  if (__BROWSER__) useEffect(() => {
    if (driveBackup) saveDrivePosition(importSite,csvFilters);
  }, [driveBackup, importSite, csvFilters]);
  if (__BROWSER__) useLayoutEffect(() => {
    const cached = cachedDriveList();
    if (cached) {
      showDrive(cached,"cache");
      setImportSite(cached.site);
      setCsvFilters(cached.filters);
    }
    const expired = () => setDriveNotice(cached
      ? "Google 연결이 만료되어 마지막 목록을 표시합니다. 사진을 보려면 다시 연결하세요."
      : "Google 연결이 만료됐어요. 기존 계정으로 이어가세요.");
    const failed = () => setDriveNotice(current => current || "일부 사진을 불러오지 못했어요. Drive 연결을 확인하세요.");
    window.addEventListener("siteboard:drive-expired", expired);
    window.addEventListener("siteboard:drive-photo-error", failed);
    const controller = new AbortController();
    refreshRequest.current = controller;
    const access = activeDriveAccess();
    if (resumeDriveView()) {
      if (!access) expired();
      else {
        if (!cached) setDriveNotice("Drive 백업 불러오는 중…");
        void latestDriveBackup(access.token, controller.signal).then(result => {
          if (controller.signal.aborted || !resumeDriveView()) return;
          if (cached?.backup.id !== result.backup.id) showDrive(result, "refresh");
        }).catch(error => {
          if (controller.signal.aborted || !resumeDriveView()) return;
          if (!activeDriveAccess()) expired();
          else setDriveNotice(cached ? "최신 백업에 연결하지 못해 마지막으로 불러온 목록을 표시합니다." :
            error instanceof TypeError ? "인터넷 연결을 확인한 뒤 Drive를 다시 열어 주세요." : error.message);
        });
      }
    }
    return () => {
      controller.abort();
      window.removeEventListener("siteboard:drive-expired",expired);
      window.removeEventListener("siteboard:drive-photo-error",failed);
    };
  }, []);
  async function openCsv(event: React.ChangeEvent<HTMLInputElement>) {
    const input = event.currentTarget;
    const file = input.files?.[0];
    if (!file) return;
    setCsvError("");
    setCsvFile(undefined);
    try {
      const parsed = readSiteboardCsv(await file.text());
      if (!parsed.rows.length) throw Error("파일에 저장된 기록이 없습니다.");
      const sites = parsed.siteColumns.flatMap((column, index) =>
        ["현장명", "현장 이름", "공사명"].includes(column) ? [index + 1] : []);
      if (sites.length === 1) showCsv(parsed, sites[0]);
      else { setCsvFile(parsed); setShowFiles(true); }
    } catch (error) {
      setShowFiles(true);
      setCsvError(error instanceof Error ? error.message : "CSV 파일을 열 수 없습니다.");
    } finally {
      input.value = "";
    }
  }
  function showCsv(file: ReturnType<typeof readSiteboardCsv>, siteColumn: number) {
    setImportVersion(v=>v+1);
    const {columns, rows, dateColumn} = file;
    const descriptionColumn = columns.indexOf("작업 내용");
    const locationColumn = columns.indexOf("상세 위치 기록");
    const posts = rows.map((values, index) => {
      const site = values[siteColumn].trim() || "현장 미지정";
      return {
        id:index + 1, site, caption:values[descriptionColumn] || site,
        location:values[locationColumn] || "", date:values[dateColumn],
        fields:values, csvRow:values,
        csvDetails:columns.map((column, index): [string, string] => [column, values[index]]).filter(([, value]) => value.trim()),
      };
    });
    posts.sort((a, b) => recordDay(b).localeCompare(recordDay(a)) || b.date.localeCompare(a.date));
    setCsvFile(undefined);
    clearDrive();
    setDemo(false);
    setCsvColumns(columns);
    setShowFiles(false);
    setImportSite(posts[0]?.site || "");
    setCsvRecords(posts);
    setCsvFilters(new URLSearchParams());
    go("records");
  }
  async function reload() {
    const request = ++sequence.current;
    try {
      const response = await fetch("/state", { cache: "no-store" });
      if (!response.ok) throw new Error("Workspace unavailable");
      const payload = await response.text();
      if (request !== sequence.current) return;
      if (lastPayload.current !== payload) {
        setData(JSON.parse(payload));
        lastPayload.current = payload;
      }
      setError(false);
    } catch {
      if (request === sequence.current) setError(true);
    }
  }
  useEffect(() => {
    const onHash = () => setHash(location.hash);
    window.addEventListener("hashchange", onHash);
    window.reloadWorkspace = reload;
    if (!browserMode) void reload();
    return () => window.removeEventListener("hashchange", onHash);
  }, []);
  useEffect(() => {
    if (data) {
      applyAppearance(data.mode, data.systemDark);
      if (!browserMode) document.title = "Siteboard ready";
      else try {localStorage.setItem("siteboard.mode",data.mode)} catch {}
    }
  }, [data]);
  const ready = !!data;
  useEffect(()=>{
    if (browserMode) document.title = (route==="preview-record" ? "기록 상세" : settingsTitle || routes[activeTab as keyof typeof routes])+" · 사이트보드";
    if(route!=="trash")device?.resetTrash();
    if(route!=="home" && route!=="preview-record")setHomeQuery("");
    setAppMessage(false);
    setShowFiles(false);
  },[route]);
  useLayoutEffect(() => {
    if (!ready) return;
    if (!history.state?.recordLink && location.hash) document.querySelector("main")?.focus({preventScroll:true});
    window.scrollTo(0, Number(history.state?.recordY) || 0);
    if (route === "records" && searchParams.get("focus") === "search" && !history.state?.recordLink) searchRef.current?.focus({preventScroll: true});
    if (history.state?.recordLink) {
      Array.from(document.querySelectorAll<HTMLAnchorElement>("main a"))
        .find(link => link.getAttribute("href") === history.state.recordLink)?.focus({ preventScroll: true });
    }
  }, [route, ready,route==="settings"?params:""]);
  function setPrivacy(field: string, value: boolean) {
    if (browserMode) {
      setData(current => current && ({ ...current, privacy: { ...current.privacy, [field]: value } }));
    } else {
      location.assign(href("setPrivacy", {field, value}));
    }
  }
  let content: ReactNode;
  if (__BROWSER__ && awaitingDrive && ["home","records","sites","site","preview-record"].includes(route)) {
    content = null;
  } else if (local && !device?.ready && ["home","records","sites","site","preview-record"].includes(route)) {
    content = <p role="status">내 기기 기록을 불러오는 중…</p>;
  } else if (displayedData && data)
    switch (route) {
      case "preview-record": {
        const post = displayedData.posts.find(p => p.id === Number(new URLSearchParams(params).get("id")));
        const list = history.state?.fromFinder && homeQuery ?
          filterPosts(displayedData.posts,new URLSearchParams({q:homeQuery})) : history.state?.recordResults ? filterPosts(displayedData.posts,source ? csvFilters : new URLSearchParams(history.state.filters)) : displayedData.posts.filter(p=>!post || p.site===post.site);
        const position = post ? list.indexOf(post) : -1;
        const adjacent = (offset:number)=>{
          const target = list[position+offset];
          if(!target) return;
          history.replaceState(history.state,"","#preview-record?id="+target.id);
          setHash(location.hash);
        };
        const details = post?.csvDetails ?? (post ? [["등록일",post.date],["작업 내용",post.caption],["위치",post.location]] : []);
        content = <>
          <div className="row detailNav"><button className="link" aria-label="목록으로 돌아가기" onClick={() => history.state?.fromWorkspace ? history.back() : go("records")}><Icon name="back" /></button><h1>기록 상세</h1>{post && position>=0 && <div>
            <button aria-label="이전 기록" disabled={!position} onClick={()=>adjacent(-1)}><Icon name="back"/></button>
            <small role="status">{position+1} / {list.length}</small>
            <button aria-label="다음 기록" disabled={position===list.length-1} onClick={()=>adjacent(1)}><Icon name="right"/></button>
          </div>}</div>
          {post ? <article className="reader">{__BROWSER__ && (!csvRecords || driveBackup) && <PhotoViewer
            image={<Photo key={post.id} post={post} hero/>} title={recordTitle(post)}
            position={position} total={list.length} onStep={adjacent}/>}<section>
            <h2><Icon name="sites"/> {post.site}</h2><dl className="recordFacts">{details.map(([label,value], index) => <div key={index}><dt>{label}</dt><dd>{value}</dd></div>)}</dl></section>
          </article> : <Empty>기록을 찾을 수 없습니다.</Empty>}
        </>;
        break;
      }
      case "sites":
        content = <Sites data={displayedData} compose={local?device?.open:undefined} editSite={local?device?.editSite:undefined} openSite={source ? (site,records) => {
          chooseSite(site);
          setCsvFilters(new URLSearchParams({site}));
          go(records?"records":"home");
        } : browserMode ? (name,records)=>{setData({...data,site:name});go(records?"records?site="+encodeURIComponent(name):"home")} : undefined} />;
        break;
      case "records":
        content = (
          <Records draft={sheetDraft} key={local?"device":csvRecords ? driveBackup ? "drive-"+driveBackup+importVersion : "csv-"+importVersion : "workspace"} params={searchParams} update={updateFilters} data={displayedData} readOnly={!!csvRecords} csv={!!csvRecords && !driveBackup}
            fieldRef={searchRef}
          />
        );
        break;
      case "drive":
        content = browserMode ? <DriveImport onOpen={(result, selectedId) => {
            refreshRequest.current?.abort();
            setDriveView(true, selectedId);
            showDrive(result);
            go("records");
          }} onForget={() => {
            clearDrive();
            if (!driveBackup) return;
            setCsvRecords(undefined);
            setCsvFilters(new URLSearchParams());
          }} /> : <Settings data={data} onPrivacy={setPrivacy} />;
        break;
      case "settings":
        content = <Settings key={hash} data={data} onPrivacy={setPrivacy} />;
        break;
      case "site":
        content = browserMode ? <Sites data={displayedData} openSite={name=>go("records?site="+encodeURIComponent(name))}/> : <Project data={data} site={site} key={site} />;
        break;
      case "trash":
        content = device ? (device.ready ? device.trashPage() : <p role="status">휴지통을 불러오는 중…</p>) : <>{(data.webFeatures ?? 0) < 3 ? <Empty>휴지통을 지원하는 앱 버전에서 사용할 수 있습니다.</Empty> :
          !data.trash?.length ? <Empty>휴지통이 비어 있습니다.</Empty> : <Trash items={data.trash}/>}</>;
        break;
      default:
        content = local && device && !device.posts.length ? (device.ready ? <StartScreen
          disabled={!!device.error}
          onCreate={()=>device.open("")}
          onFile={openCsv}
          onExample={()=>{clearDrive();setShowFiles(false);setDemo(true)}}
        /> : <p role="status">기록 불러오는 중…</p>) : <Notebook data={displayedData} imported={!!source}
          finder={<Finder data={displayedData} value={homeQuery} setValue={setHomeQuery}/>} />;
    }
  const availableSites=displayedData ? siteNames(displayedData) : [];
  const requestedSite=(route==="records" && site) || displayedData?.site || "";
  const targetSite=availableSites.includes(requestedSite) ? requestedSite : availableSites[0] || "";
  const draft=displayedData?.drafts?.includes(targetSite);
  const canWrite=displayedData && ["home","records","sites","settings"].includes(route) &&
    (device ? local && device.ready && !device.error && !firstVisit : (displayedData.webFeatures??0)>=4 && !!targetSite);
  const [studioState,showStudioState]=useState("");
  const studio=async()=>{
    if(!displayedData||studioState==="작업실 준비 중…")return;
    try {
      showStudioState("작업실 준비 중…");
      if(!window.launchStudio)await new Promise<void>((resolve,reject)=>{
        const css=document.createElement("link");css.rel="stylesheet";css.href="./studio.css";document.head.append(css);
        const script=document.createElement("script");script.src="./studio.js";script.onload=()=>resolve();script.onerror=reject;document.head.append(script);
      });
      showStudioState("");
      window.launchStudio!({posts:displayedData.posts,ids:sheetDraft.ids,site:targetSite,
        ...(local&&device?device.session():{}),close:()=>{}});
    }catch{showStudioState("작업실을 열지 못했습니다. 연결을 확인하고 다시 시도하세요.")}
  };
  const writeLabel=draft?"이어쓰기":"기록 작성";
  return (
    <UiProvider mode={data?.mode} systemDark={data?.systemDark}>
      {((!settingsTitle && route === "home") || browserMode) && <header className="workspaceBar">
        <a href="#home" className="brandWordmark"><span><Icon name="sites" /></span>사이트보드</a>
        {browserMode && <span className="source">{driveBackup || awaitingDrive ? "Drive 백업" : csvRecords ? "CSV 기록" : local ? "내 기기" : "예시 데이터"}</span>}
        {firstVisit && !showFiles ? <a className="iconLink" href="#settings" aria-label="설정 열기"><Icon name="settings"/></a> : browserMode ?
          <UnstyledButton className="dataToggle" aria-expanded={showFiles} aria-controls={showFiles ? "importPanel" : undefined} onClick={() => setShowFiles(!showFiles)}>
            <Icon name="csv" />{csvRecords ? "기록 전환" : "내 기록 열기"}<Icon name={showFiles ? "up" : "down"} />
          </UnstyledButton> : <time className="homeDate" dateTime={localDay(0)}>{new Date().toLocaleDateString("ko-KR",{month:"long",day:"numeric",weekday:"short"})}</time>}
      </header>}
      {(!data || error) && (
        <p id="status" role="status">
          {error ? (
            <button onClick={reload}>기록 다시 불러오기</button>
          ) : (
            "기록을 불러오는 중…"
          )}
        </p>
      )}
      <main tabIndex={-1} data-web={browserMode || undefined} data-screen={route} className={activeTab === "settings" || settingsTitle ? "settingsPage" : undefined} onClickCapture={event => {
        if (!(event.target instanceof Element)) return;
        const link = event.target.closest<HTMLAnchorElement>("a");
        if ((route === "records" || route==="home") && link) history.replaceState({recordY:window.scrollY, recordLink:link.getAttribute("href")},"",location.href);
        if (!browserMode) return;
        if(source && link?.closest(".finder") && link.hash.startsWith("#records?")){
          event.preventDefault();
          setCsvFilters(new URLSearchParams(link.hash.split("?")[1]));
          go("records");
          return;
        }
        if (source && link?.hash.startsWith("#records?scope=current")) {
          event.preventDefault();
          const filters = new URLSearchParams(link.hash.split("?")[1]);
          filters.delete("scope");
          filters.set("site", displayedData?.site || "");
          setCsvFilters(filters);
          go("records");
          return;
        }
        if (link?.getAttribute("href")?.startsWith("/action?") && !link.classList.contains("themeOption")) {
          event.preventDefault();
          const action = new URL(link.href).searchParams.get("do");
          if (action === "detail") {
            history.pushState({fromWorkspace:true,fromFinder:!!link.closest(".finder"),recordResults:route==="records",filters:source ? undefined : params},"", "#preview-record?id=" + new URL(link.href).searchParams.get("id"));
            setHash(location.hash);
          }
          else if (action === "select") {
            const site = new URL(link.href).searchParams.get("site") ?? "";
            if (source) setImportSite(site);
            else setData(current => current && ({...current, site}));
          }
          else if (action === "saveTheme") {
            const mode = new URL(link.href).searchParams.get("mode") as AppearanceKey;
            if (Object.prototype.hasOwnProperty.call(appearanceOptions, mode)) setData(current => current && ({...current, mode}));
          } else setAppMessage(true);
        }
      }}>
        {__BROWSER__ && driveNotice && route !== "drive" && <div role="status" className="driveNotice">
          <span>{driveNotice}</span><a className="link" href="#drive">Drive 열기</a>
          <button type="button" className="link" onClick={() => { if (!driveBackup) clearDrive(); else setDriveNotice(""); }}>{awaitingDrive ? "내 기기 열기" : "닫기"}</button>
        </div>}
        {browserMode && showFiles && <section id="importPanel" className="csvToolbar" aria-label="내 기록 열기" onKeyDown={event=>{
          if(event.key==="Escape"){setShowFiles(false);document.querySelector<HTMLButtonElement>(".dataToggle")?.focus()}
        }}>
          <h2>내 기록 열기</h2>
          <div className="csvActions">
            <a className="link" href="#drive" onClick={()=>setShowFiles(false)}><Icon name="cloud"/><span>Google Drive<small>사진과 기록 불러오기</small></span></a>
            <label className="action csvFile"><Icon name="csv"/><span>CSV 파일<small>기록만 불러오기</small></span>
              <input type="file" accept=".csv,text/csv" onChange={openCsv} />
            </label>
          </div>
          {csvError && <p role="alert">{csvError}</p>}
          {csvFile && <label className="csvColumns">현장 이름으로 사용할 열
            <select defaultValue="" onChange={event => showCsv(csvFile, Number(event.target.value))}>
              <option value="" disabled>열 선택</option>
              {csvFile.siteColumns.map((column, index) => <option value={index + 1} key={index}>{column || `열 ${index + 2}`}</option>)}
            </select>
          </label>}
          {device && !local && <button type="button" className="link" onClick={()=>{
            setCsvRecords(undefined);clearDrive();setCsvColumns(undefined);setImportSite("");setCsvFilters(new URLSearchParams());setDemo(false);go("home");setShowFiles(false);
          }}>내 기기 기록 {device.posts.length}건 보기 <Icon name="right"/></button>}
          {csvRecords ? <div className="row csvStatus"><small role="status">불러온 기록 {csvRecords.length}건 · {driveBackup ? `Drive 백업 ${driveBackup}` : "현재 탭에서 보기"}</small>
            <button className="link" onClick={() => { setDemo(true); setShowFiles(false); setCsvFile(undefined); setCsvError(""); setCsvRecords(undefined); setCsvColumns(undefined); clearDrive(); setCsvFilters(new URLSearchParams()); go("records"); }}>예시로 돌아가기</button>
          </div> : <small>앱에서 내보낸 CSV는 이 탭에서만 열립니다.</small>}
        </section>}
        {settingsTitle && <div className="settingsBar">
          <button type="button" aria-label={routes[activeTab as keyof typeof routes] + "으로 돌아가기"} onClick={() => go(activeTab)}><Icon name="back" /></button>
          <h1>{settingsTitle}</h1>
        </div>}
        {!settingsTitle && subpages.includes(route) && (
          <button
            className="link"
            onClick={() => go(parentTab[route] || "home")}
          >
            <Icon name="back" /> 돌아가기
          </button>
        )}
        {device?.error && <p role="alert">{device.error}</p>}
        {route!=="records" && !!sheetDraft.ids.length && <button className="resumeSheet" onClick={()=>go(source?"records":"records?"+(sheetDraft.filters||""))}><Icon name="pdf"/>사진대지 이어서 만들기 · {sheetDraft.ids.length}장<Icon name="right"/></button>}
        {["home","settings","records"].includes(route)&&!displayedData?.csvColumns && (browserMode||((data?.webFeatures??0)>=11))&&
          <div className="studioEntry">
            {browserMode?<button onClick={studio}><Icon name="manageRecords"/>현장 작업실 <small>사진 편집 · 보고서 · 공유</small><Icon name="right"/></button>:
              <a className="action" href={href("studio",{site:targetSite})} onClick={e=>{e.currentTarget.href=href("studio",{site:targetSite,ids:sheetDraft.ids.join(",")})}}><Icon name="manageRecords"/>현장 작업실 <small>사진 편집 · 보고서</small><Icon name="right"/></a>}
            {studioState&&<small role="status">{studioState}</small>}
          </div>}
        {content}
        {device && route==="settings" && <Paper className="storagePanel">
          <Icon name="device"/><div><h2>내 기기 기록 {device.posts.length}건</h2>
          <p>사진과 기록은 이 브라우저에 저장됩니다. 사이트 데이터를 삭제하면 함께 사라집니다.</p></div>
          <Button variant="light" onClick={()=>{
            setCsvRecords(undefined);clearDrive();setCsvColumns(undefined);
            setCsvFilters(new URLSearchParams());setImportSite("");setDemo(false);go("home");
          }}>내 기기 열기</Button>
          <a className="trashLink" href="#trash"><Icon name="delete"/>내 기기 휴지통 <span>{device.trashCount}건</span><Icon name="right"/></a>
        </Paper>}
        {device && local && route==="preview-record" && (()=>{
          const post=device.posts.find(p=>p.id===Number(new URLSearchParams(params).get("id")));
          return post && <div className="dock deviceDock"><Button className="action primary" leftSection={<Icon name="edit"/>} onClick={()=>device.open(post.site,post.id)}>기록 수정</Button>
            <Button variant="light" className="action repeatRecord" leftSection={<Icon name="add"/>} onClick={()=>device.open(post.site,post.id,true)}>같은 내용으로 작성</Button>
          </div>
        })()}
        {device?.render(site=>{
          setHomeQuery("");
          if(site) chooseSite(site);
          setCsvFilters(new URLSearchParams());
          setShowFiles(false);
          go("home");
        })}

        {browserMode && appMessage && <aside className="previewToast" role="status">
          Android 앱에서 사용할 수 있습니다.<button onClick={() => setAppMessage(false)}>닫기</button></aside>}
      </main>
      {data && (
        <nav id="tabs" className="tabs" aria-label="주 메뉴">
          <a className="railBrand" href="#home"><Icon name="sites"/>사이트보드</a>
          {Object.entries(routes)
            .map(([key, label]) => (
              <Fragment key={key}>
              {key==="records" && canWrite && <div className="quickWrite">
                {device ? <button onClick={()=>device.open(targetSite)}><Icon name="add"/>{writeLabel}</button> :
                  <a href={href("compose",{site:targetSite})}><Icon name={draft?"edit":"camera"}/>{writeLabel}</a>}
              </div>}
              <UnstyledButton
                aria-current={activeTab === key ? "page" : undefined}
                onClick={() => {
                  if (route===key) {if(key==="settings" && params)go("settings");if(key==="home")setHomeQuery("");window.scrollTo(0,0);return}
                  if (key==="records" && source && csvFilters.has("select")) updateFilters("select","");
                  go(key);
                }}
              >
                <span className="tabIcon"><Icon name={key as keyof typeof routes} /></span>
                {label}
              </UnstyledButton>
              </Fragment>
            ))}
        </nav>
      )}
    </UiProvider>
  );
}

if (__BROWSER__ && "serviceWorker" in navigator) {
  navigator.serviceWorker.register("./sw.js").catch(()=>{});
}
createRoot(document.querySelector("#app")!).render(<Workspace />);
