import { Fragment, useEffect, useRef, useState } from "react";
import type { ReactNode } from "react";
import { createRoot } from "react-dom/client";
import { appearanceOptions, applyAppearance, type AppearanceKey } from "./appearance";

type Post = {
  id: number;
  site: string;
  caption: string;
  date: string;
  location: string;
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
  trash?: Omit<Post, "location">[];
  schedule: Schedule[];
  site: string;
  mode: AppearanceKey;
  systemDark?: boolean;
  webFeatures?: number;
  meta?: ProjectMeta[];
  privacy?: Record<string, boolean>;
};
type Args = Record<string, string | number | boolean>;
const routes = {
  home: "홈",
  sites: "현장",
  records: "기록",
  inspection: "점검",
  settings: "설정",
};
const subpages = ["site", "appearance", "privacy", "calendar", "trash"];
const paths: Record<string, string> = {
  search: "M16.8 16.8 22 22 M18.5 10.5a8 8 0 1 1-16 0 8 8 0 0 1 16 0",
  down: "m6 9 6 6 6-6",
  right: "m9 5 7 7-7 7",
  home: "M3 10l9-7 9 7v11h-6v-7H9v7H3z",
  sites: "M2 6h8l2 3h10v12H2z",
  records: "M5 3h14v18H5z M8 8h8 M8 12h8 M8 16h5",
  inspection: "M3 6h18v15H3z M7 3v6 M17 3v6 M7 14l3 3 7-6",
  settings: "M3 7h18 M3 17h18 M8 4v6 M16 14v6",
  camera: "M3 7h4l2-3h6l2 3h4v13H3z M16 13a4 4 0 1 1-8 0 4 4 0 0 1 8 0",
  gallery: "M3 4h18v16H3z M3 17l6-6 4 4 3-3 5 5 M16 8h1",
};
function Icon({ name }: { name: string }) {
  return (
    <svg viewBox="0 0 24 24" aria-hidden="true">
      <path
        d={paths[name]}
        fill="none"
        stroke="currentColor"
        strokeWidth="1.8"
        strokeLinejoin="round" strokeLinecap="round"
      />
    </svg>
  );
}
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
  return (
    <a className={className} href={href(action, args, web)}>
      {children}
    </a>
  );
}
function Row({
  label,
  sub,
  action,
  args,
  web,
}: {
  label: string;
  sub?: string;
  action: string;
  args?: Args;
  web?: boolean;
}) {
  return (
    <Action action={action} args={args} web={web} className="item">
      <span>
        <b>{label}</b>
        {sub && <small>{sub}</small>}
      </span>
    </Action>
  );
}
function Photo({ post, hero = false }: { post: Post; hero?: boolean }) {
  const [unavailable, setUnavailable] = useState<number>();
  if (unavailable === post.id) return <span className={hero ? "photoFallback hero" : "photoFallback"} role="img" aria-label={`${post.caption} · 사진 없음`}><Icon name="gallery" /></span>;
  return (
    <img
      className={hero ? "hero" : undefined}
      src={pagesPreview ? (post.id === 1 ? "./preview-site.jpg" : `./preview-${post.id}.jpg`) : `/photo/${post.id}`}
      alt={post.caption}
      loading="lazy"
      onError={() => setUnavailable(post.id)}
    />
  );
}
function RecordCard({ post, tile = false }: { post: Post; tile?: boolean }) {
  return (
    <Action
      action="detail"
      args={{ id: post.id }}
      className={tile ? "tile" : "item"}
    >
      <Photo post={post} />
      <span>
        <b>{post.caption}</b>
        <small>{post.date}</small>
      </span>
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
  return (
    <input
      ref={fieldRef}
      className="search"
      type="search"
      enterKeyHint="search"
      placeholder={label}
      aria-label={label}
      value={value}
      onChange={(e) => onChange(e.currentTarget.value)}
    />
  );
}
const contains = (text: string, query: string) =>
  text.toLocaleLowerCase().includes(query.trim().toLocaleLowerCase());
const Empty = ({ children }: { children: ReactNode }) => (
  <p className="empty">{children}</p>
);
function SitePicker({
  data,
  site,
}: {
  data: Data;
  site: string;
}) {
  const dialog = useRef<HTMLDialogElement>(null);
  const [query, setQuery] = useState("");
  const names = [...new Set(data.posts.map((p) => p.site))];
  if (!names.length) return null;
  const found = names.filter((name) =>
    contains(name || "전체 현장", query),
  );
  return (
    <div className="siteSelect">
      <button
        className="siteButton"
        aria-haspopup="dialog"
        onClick={() => dialog.current?.showModal()}
      >
        <span className="siteButtonLabel">

          <b>{site || "전체 현장"}</b>
        </span>
        <Icon name="down" />
      </button>
      <dialog className="siteDialog" aria-label="현장 선택" ref={dialog}>
        <div className="row">
          <h2>현장 선택</h2>
          <button className="link" onClick={() => dialog.current?.close()}>
            닫기
          </button>
        </div>
        <Search label="현장 이름 검색" value={query} onChange={setQuery} />
        <div className="list">
          {found.map((name) => (
            <a
              key={name}
              className="item"
              href={href("select", { site: name })}
              onClick={() => dialog.current?.close()}
            >
              <span>
                <b>{name || "전체 현장"}</b>
                {name === site && <small>선택됨</small>}
              </span>
            </a>
          ))}
          {!found.length && <Empty>검색 결과가 없습니다.</Empty>}
        </div>
      </dialog>
    </div>
  );
}
function Capture({ site, fixed = false }: { site: string; fixed?: boolean }) {
  return (
    <div className={fixed ? "dock row" : "captureRow"}>
      <Action action="camera" args={{ site }} className="action primary">
        <Icon name="camera" />사진 촬영
      </Action>
      <Action action="gallery" args={{ site }}>
        <Icon name="gallery" />앨범
      </Action>
    </div>
  );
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
function Notebook({ data }: { data: Data }) {
  const site = data.posts.some((post) => post.site === data.site)
    ? data.site
    : data.posts[0]?.site || "";
  const posts = data.posts.filter((post) => post.site === site);
  const first = posts[0];
  return (
    <>
      <section className="siteIntro" aria-label="현장 브리핑">
        {first ? <SitePicker data={data} site={site} /> : <h1>현장 기록</h1>}
        {first && <div className="siteFacts">
          <a href={href("site", {site}, (data.webFeatures ?? 0) >= 2)}>사진 {posts.length}장</a>
          <a href="#inspection">다음 점검 · {data.schedule.find(s => s.site === site)?.date || "일정 없음"}</a>
        </div>}
      </section>
      {first ? <>
        <Action action="detail" args={{id:first.id}} className="leadPhoto">
          <Photo post={first} hero />
          <div><span><small>{first.date}</small><b>{first.caption}</b></span><Icon name="right" /></div>
        </Action>
        <div className="row galleryHeading"><h2>최근 사진 기록</h2>
          <Action action="site" args={{site}} web={(data.webFeatures ?? 0) >= 2} className="link">전체 보기</Action>
        </div>
        <div className="contactSheet">
          {posts.slice(posts.length > 1 ? 1 : 0, 9).map(post => <Action key={post.id} action="detail" args={{id:post.id}} className="contactPhoto">
            <Photo post={post} />
          </Action>)}
        </div>
      </> : <section className="emptyStart">
        <Icon name="camera" /><h2>첫 현장 사진을 남겨보세요</h2>
        <p>사진을 찍거나 앨범에서 고른 뒤 현장 이름을 입력하면 기록이 시작됩니다.</p>
      </section>}
      <Capture site={site} fixed />
    </>
  );
}
function Sites({ data }: { data: Data }) {
  const [query, setQuery] = useState("");
  const groups = groupBy(data.posts, (p) => p.site);
  const found = groups.filter(([site]) => contains(site, query));
  return (
    <>
      <div className="briefTitle"><h1>내 현장</h1><span>{groups.length}곳</span></div>
      {groups.length ? (
        <>
          <Search label="현장 이름 찾기" value={query} onChange={setQuery} />
          <div className="list">
            {found.map(([site, items]) => (
              <Action key={site} action="site" args={{site}} web={(data.webFeatures ?? 0) >= 2} className="siteEntry">
                <Photo post={items[0]} />
                <span><b>{site}</b><small>사진 {items.length}장 · {items[0].date}</small></span>
                {site === data.site && <strong>선택됨</strong>}<Icon name="right" />
              </Action>
            ))}
            {!found.length && <Empty>일치하는 현장이 없습니다.</Empty>}
          </div>
        </>
      ) : (
        <Empty>사진을 기록하면 여기에 현장이 생깁니다.</Empty>
      )}      <div className="siteTools"><Action action="camera" className="action primary">새 현장 기록</Action><Action action="manageSites" className="action">현장 관리</Action></div>

    </>
  );
}
function Records({
  data,
  query,
  setQuery,
  fieldRef,
}: {
  data: Data;
  query: string;
  setQuery: (v: string) => void;
  fieldRef: React.Ref<HTMLInputElement>;
}) {
  const found = data.posts.filter((p) =>
    [p.site, p.caption, p.location, p.date].some((s) =>
      contains(s || "", query),
    ),
  );
  return (
    <>
      <h1>기록 검색</h1>
      <Search
        label="현장명, 작업 내용, 위치 검색"
        value={query}
        onChange={setQuery}
        fieldRef={fieldRef}
      />
      <Action action="manageRecords" className="link">
        기록 관리 및 내보내기
      </Action>
      <div className="list">
        <small className="count">
          {query.trim() ? "검색 결과" : "전체 기록"} {found.length}건
        </small>
        {found.map((p) => (
          <RecordCard key={p.id} post={p} />
        ))}
        {!found.length && <Empty>표시할 기록이 없습니다.</Empty>}
      </div>
    </>
  );
}
function Settings({ data }: { data: Data }) {
  const [query, setQuery] = useState("");
  const web = (data.webFeatures ?? 0) >= 2;
  type Option = [label: string, action: string, description?: string];
  const groups: { title: string; options: Option[] }[] = [
    {
      title: "Google Drive 및 데이터",
      options: [
        ...((data.webFeatures ?? 0) >= 3 ? ([["사진 휴지통", "trash", "삭제한 사진 기록 복구"]] satisfies Option[]) : []),
        ["클라우드 백업", "cloud", "Google 계정 연결 · 백업 · 복원"],
        ["설정 백업 및 복원", "backup"],
        ["기록 CSV 내보내기", "csv"],
        ...(web ? ([["데이터 관리", "dataTools"]] satisfies Option[]) : []),
      ],
    },
    {
      title: "기록 환경",
      options: [
        ...(web ? ([["화면 모드", "appearance", appearanceOptions[data.mode]?.label]] satisfies Option[]) : []),
        ["현장 입력 항목", "fields"],
        ["워터마크", "watermark"],
        ["촬영 및 개인정보", "privacy"],
        ...(web ? ([["기록 템플릿", "templates"], ["알림 설정", "notifications"]] satisfies Option[]) : []),
      ],
    },
    { title: "지원", options: [["앱 정보", "info"]] },
  ];
  const visible = groups.map(({ title, options }) => ({
    title,
    options: options.filter(([label, , detail]) => contains([title, label, detail].join(" "), query)),
  })).filter(({ options }) => options.length > 0);
  return (
    <>
      <h1>설정</h1>
      <Search label="설정 찾기" value={query} onChange={setQuery} />
      {visible.map(({ title, options }) => (
        <section key={title} className="settingsGroup">
          <h2>{title}</h2>
          <div className="list">
            {options.map(([label, action, sub]) => (
              <Row key={action} label={label} action={action} sub={sub} web={web} />
            ))}
          </div>
        </section>
      ))}
      {!visible.length && <Empty>일치하는 설정이 없습니다.</Empty>}
    </>
  );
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
      <h1>{site || "현장 기록"}</h1>
      <p>
        {posts.length}건의 기록 · {meta.status}
      </p>
      {!!posts.length && (
        <Action className="action primary" action="projectPdf" args={{ site }}>
          PDF 보고서 저장
        </Action>
      )}
      <details className="picker">
        <summary>현장 관리</summary>
        <Action
          action="projectOption"
          args={{ site, field: "favorite", value: !meta.favorite }}
        >
          {meta.favorite ? "즐겨찾기 해제" : "즐겨찾기 추가"}
        </Action>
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
        {(data.webFeatures ?? 0) >= 3 && <Action action="trashSite" args={{site}} className="dangerAction">현장 삭제</Action>}
      </details>
      <h2>현장 기록</h2>
      {groupBy(posts, post => post.date.split(" ")[0]).map(([day, records]) => <section key={day}>
        <h3 className="dayHeading">{day}</h3>
        <div className="grid">{records.map(post => <RecordCard key={post.id} post={post} tile />)}</div>
      </section>)}
      <Capture site={site} fixed />
    </>
  );
}
function Appearance({ mode, onPreviewChange }: {
  mode: AppearanceKey;
  onPreviewChange?: (mode: AppearanceKey) => void;
}) {
  return (
    <>
      <h1>화면 모드</h1>
      <div className="appearanceOptions">
        {(Object.entries(appearanceOptions) as [AppearanceKey, {label: string; description: string}][]).map(([key, option]) => (
          <a
            key={key}
            href={href("saveTheme", { mode: key })}
            className="themeOption"
            aria-current={mode === key || undefined}
            onClick={onPreviewChange ? (event) => { event.preventDefault(); onPreviewChange(key); } : undefined}
          >
            <span><b>{option.label}</b><small>{option.description}</small></span>
            {mode === key && <strong>사용 중</strong>}
          </a>
        ))}
      </div>
    </>
  );
}
function Privacy({ data }: { data: Data }) {
  return (
    <>
      <h1>촬영 및 개인정보</h1>
      {[
        [
          "gps_enabled",
          "촬영 위치 기록",
          "위치 권한을 허용하면 촬영 위치를 기록합니다.",
        ],
        [
          "privacy_blur_mode",
          "개인정보 흐림 처리",
          "사진 속 얼굴과 개인정보 보호 기능을 사용합니다.",
        ],
        [
          "pdf_multi_mode",
          "PDF 다중 선택",
          "기록을 여러 개 선택해 PDF를 만듭니다.",
        ],
      ].map(([field, label, detail]) => {
        const enabled = Boolean(data.privacy?.[field]);
        return (
          <a
            key={field}
            className="item"
            role="switch"
            aria-checked={enabled}
            href={href("setPrivacy", { field, value: !enabled })}
          >
            <span>
              <b>{label}</b>
              <small>{detail}</small>
            </span>
            <b>{enabled ? "켜짐" : "꺼짐"}</b>
          </a>
        );
      })}
    </>
  );
}
function CalendarPage({ schedule }: { schedule: Schedule[] }) {
  return (
    <>
      <h1>점검 캘린더</h1>
      {!schedule.length && <Empty>등록된 점검 일정이 없습니다.</Empty>}
      {groupBy(schedule, (s) => s.date.slice(0, 7)).map(([month, items]) => (
        <Fragment key={month}>
          <h2>{month}</h2>
          {items.map((s) => (
            <Row
              key={s.id}
              label={s.site}
              action="complete"
              args={{ id: s.id }}
              sub={`${s.date} · ${s.note}`}
            />
          ))}
        </Fragment>
      ))}
      <Action action="schedule">일정 관리</Action>
    </>
  );
}
const dateKey = (d: Date) =>
  [
    d.getFullYear(),
    String(d.getMonth() + 1).padStart(2, "0"),
    String(d.getDate()).padStart(2, "0"),
  ].join("-");
function Inspection({ data }: { data: Data }) {
  const now = new Date(),
    today = dateKey(now);
  const [day, setDay] = useState(today);
  const week = Array.from(
    { length: 7 },
    (_, i) =>
      new Date(
        now.getFullYear(),
        now.getMonth(),
        now.getDate() - ((now.getDay() + 6) % 7) + i,
      ),
  );
  const due = data.schedule.filter((s) => s.date === day);
  return (
    <>
      <h1>오늘의 점검</h1>
      <div className="week">
        {week.map((date, i) => (
          <button
            key={i}
            className={day === dateKey(date) ? "selected" : ""}
            onClick={() => setDay(dateKey(date))}
          >
            {"월화수목금토일"[i]} {date.getDate()}
          </button>
        ))}
      </div>
      <h2>{day === today ? "오늘 점검할 현장" : `${day} 점검`}</h2>
      {!due.length && <Empty>예정된 점검이 없습니다.</Empty>}
      {due.map((s) => (
        <section key={s.id} className="card">
          <h2>{s.site}</h2>
          <p>{s.note}</p>
          <Action
            action="camera"
            args={{ site: s.site }}
            className="action primary"
          >
            사진으로 기록
          </Action>
          <Action action="complete" args={{ id: s.id }} className="link">
            점검 완료
          </Action>
        </section>
      ))}
      <h2>다음 일정</h2>
      {data.schedule
        .filter((s) => s.date > day)
        .slice(0, 3)
        .map((s) => (
          <Row
            key={s.id}
            label={s.site}
            action="schedule"
            sub={`${s.date} · ${s.note}`}
          />
        ))}
      <Action action="schedule">점검 일정 관리</Action>
      <Action
        action="calendar"
        className="link"
        web={(data.webFeatures ?? 0) >= 2}
      >
        캘린더
      </Action>
    </>
  );
}
declare global {
  interface Window {
    reloadWorkspace?: () => Promise<void>;
  }
}
const pagesPreview = location.hostname === "leean0121.github.io";
const previewData: Data = {
  posts: [
    {id: 1, site: "성수 현장", caption: "콘크리트 골조 시공 확인", date: "2026-12-01", location: "지상 3층"},
    ...["기둥 간격 확인","바닥 철근 결속","계단실 마감","천장 배관 점검"].map((caption,index) => ({
      id: index+2, site: "성수 현장", caption, date: "2026-11-30", location: "지상 2층"
    })),
  ],
  schedule: [{id: 1, site: "성수 현장", note: "골조 점검", date: "2026-12-04"}],
  site: "성수 현장",
  mode: "notebook",
  webFeatures: 2,
  privacy: {},
};

function Workspace() {
  const [hash, setHash] = useState(location.hash);
  const [data, setData] = useState<Data | undefined>(pagesPreview ? previewData : undefined);
  const [appMessage, setAppMessage] = useState(false);
  const [error, setError] = useState(false);
  const [query, setQuery] = useState("");
  const sequence = useRef(0),
    lastPayload = useRef("");
  const searchRef = useRef<HTMLInputElement>(null);
  const [name, params] = hash.slice(1).split("?");
  const route =
    Object.prototype.hasOwnProperty.call(routes, name) ||
    subpages.includes(name)
      ? name
      : pagesPreview && name === "preview-record" ? name : "home";
  const site = new URLSearchParams(params).get("site") ?? "";
  const parentTab: Record<string, string> = {
    "preview-record": "records",
    trash: "settings",
    site: "sites",
    appearance: "settings",
    privacy: "settings",
    calendar: "inspection",
  };
  const activeTab = parentTab[route] ?? route;
  const go = (to: string) => {
    location.hash = to;
  };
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
    const onHash = () => {
      setHash(location.hash);
      scrollTo(0, 0);
    };
    window.addEventListener("hashchange", onHash);
    window.reloadWorkspace = reload;
    if (!pagesPreview) void reload();
    return () => window.removeEventListener("hashchange", onHash);
  }, []);
  useEffect(() => {
    if (data) {
      applyAppearance(data.mode, data.systemDark);
      if (!pagesPreview) document.title = "Siteboard ready";
    }
  }, [data]);
  let content: ReactNode;
  if (data)
    switch (route) {
      case "preview-record": {
        const post = previewData.posts.find(p => p.id === Number(new URLSearchParams(params).get("id"))) || previewData.posts[0];
        content = <><a className="link" href="#home">‹ 홈</a><h1>기록 상세</h1><Photo post={post} hero />
          <h2>{post.site}</h2><dl className="recordFacts">{[["기록 일자",post.date],["작업 내용",post.caption],["위치",post.location]].map(([label,value]) => <div key={label}><dt>{label}</dt><dd>{value}</dd></div>)}</dl></>;
        break;
      }
      case "sites":
        content = <Sites data={data} />;
        break;
      case "records":
        content = (
          <Records
            data={data}
            query={query}
            setQuery={setQuery}
            fieldRef={searchRef}
          />
        );
        break;
      case "inspection":
        content = <Inspection data={data} />;
        break;
      case "settings":
        content = <Settings data={data} />;
        break;
      case "site":
        content = <Project data={data} site={site} key={site} />;
        break;
      case "trash":
        content = <><h1>사진 휴지통</h1>{(data.webFeatures ?? 0) < 3 ? <Empty>휴지통을 지원하는 앱 버전에서 사용할 수 있습니다.</Empty> :
          !data.trash?.length ? <Empty>휴지통이 비어 있습니다.</Empty> : <>
            <p>사진을 복구하면 원래 현장의 기록에 다시 표시됩니다.</p>
            {data.trash.map(post => <div key={post.id} className="restoreRow">
              <span><b>{post.caption}</b><small>{post.site} · {post.date}</small></span>
              <Action action="restoreRecord" args={{id: post.id}}>복구</Action>
            </div>)}</>}</>;
        break;
      case "appearance":
        content = <Appearance mode={data.mode} onPreviewChange={pagesPreview ? (mode) => {
          setData(current => current && { ...current, mode });
        } : undefined} />;
        break;
      case "privacy":
        content = <Privacy data={data} />;
        break;
      case "calendar":
        content = <CalendarPage schedule={data.schedule} />;
        break;
      default:
        content = <Notebook data={data} />;
    }
  return (
    <>
      <header>
        <strong>
          사이트보드
        </strong>
        <button
          id="search" aria-label="기록 검색"
          className="link"
          onClick={() => {
            go("records");
            setTimeout(() => searchRef.current?.focus(), 60);
          }}
        >
          <Icon name="search" />
        </button>
      </header>
      {(!data || error) && (
        <p id="status" role="status">
          {error ? (
            <button onClick={reload}>기록 다시 불러오기</button>
          ) : (
            "기록을 불러오는 중…"
          )}
        </p>
      )}
      <main onClickCapture={event => {
        if (!pagesPreview || !(event.target instanceof Element)) return;
        const link = event.target.closest<HTMLAnchorElement>("a");
        if (link?.getAttribute("href")?.startsWith("/action?") && !link.classList.contains("themeOption")) {
          event.preventDefault();
          const action = new URL(link.href).searchParams.get("do");
          if (action === "detail") go(`preview-record?id=${new URL(link.href).searchParams.get("id")}`);
          else if (action !== "select") setAppMessage(true);
        }
      }}>
        {subpages.includes(route) && (
          <button
            className="link"
            onClick={() => go(parentTab[route] || "home")}
          >
            ‹ 돌아가기
          </button>
        )}
        {content}
        {pagesPreview && <small className="previewNote">예시 데이터로 보는 웹 미리보기</small>}
        {pagesPreview && appMessage && <aside className="previewToast" role="status">
          Android 앱에서 사용할 수 있습니다.<button onClick={() => setAppMessage(false)}>닫기</button></aside>}
      </main>
      {data && (
        <nav id="tabs" className="tabs" aria-label="주 메뉴">
          {Object.entries(routes)

            .map(([key, label]) => (
              <button
                key={key}
                aria-current={activeTab === key ? "page" : undefined}
                onClick={() => go(key)}
              >
                <Icon name={key} />
                {label}
              </button>
            ))}
        </nav>
      )}
    </>
  );
}

createRoot(document.querySelector("#app")!).render(<Workspace />);
