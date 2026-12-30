import { useKeyboardVisibility } from "./keyboard";
import { Icon } from "./icons";
import { Button, TextInput, Textarea, Paper, Switch } from "@mantine/core";
import { UiProvider } from "./UiProvider";
import { Fragment, useEffect, useLayoutEffect, useRef, useState } from "react";
import { createRoot } from "react-dom/client";
import { applyAppearance, type AppearanceKey } from "./appearance";

const titles: Record<string, string> = {
  Sub: "새 기록",
  Detail: "기록 상세",
  ProjectDetail: "현장 기록",
  Sites: "현장 관리",
  Main: "기록 관리",
  AppearanceSettings: "화면 테마",
  CloudBackup: "Google Drive 백업",
  SettingsBackup: "설정 백업 및 복원",
  FieldSettings: "입력 항목",
  WatermarkMenu: "워터마크",
  WatermarkSettings: "워터마크 편집",
  CapturePrivacySettings: "촬영 및 개인정보",
  InspectionSchedule: "점검 일정 관리",
  InspectionCalendar: "점검 캘린더",
  AppInfo: "앱 정보",
  PermissionInfo: "앱 권한",
  Permission: "권한 안내",
  DataManagement: "데이터 관리",
  NotificationSettings: "알림 설정",
  TemplateManager: "기록 템플릿",
  ProjectWidgetConfig: "위젯 설정",
  BatchEdit: "사진 일괄 등록",
};
const guides: Record<string, [React.ComponentProps<typeof Icon>["name"], string]> = {
  FieldSettings: ["fields","표시할 항목과 입력 순서를 정하세요."],
  TemplateManager: ["templates","자주 쓰는 작업 내용을 미리 저장하세요."],
  WatermarkMenu: ["watermark","사진에 넣을 보드의 형식과 위치를 설정하세요."],
  WatermarkSettings: ["watermark","미리보기로 보드 위치와 글자 크기를 확인하세요."],
  SettingsBackup: ["backup","양식과 앱 설정을 관리합니다. 사진은 Google Drive 백업에 포함됩니다."],
  NotificationSettings: ["notifications","현장 점검과 기록 알림을 선택하세요."],
  CapturePrivacySettings: ["privacy","촬영 위치와 사진 속 개인정보를 관리하세요."],
  PermissionInfo: ["privacy","기능별로 필요한 권한을 확인하세요."],
};
const settingsScreens = new Set([
  "AppearanceSettings","CloudBackup","SettingsBackup","FieldSettings","WatermarkMenu","WatermarkSettings",
  "CapturePrivacySettings","AppInfo","PermissionInfo","DataManagement","NotificationSettings","TemplateManager",
]);
const watermarkSections: Record<string, string> = {
  PREVIEW:"미리보기", THEME:"스타일", POSITION:"표시 위치", "FINE TUNE":"여백과 크기", "FONT & COLOR":"글꼴과 색상",
};
const settingsLabels: Record<string, string> = {
  sbMarginX:"가로 여백", sbMarginY:"세로 여백", sbFontSize:"글씨 크기",
  sbRed:"빨간색", sbGreen:"초록색", sbBlue:"파란색", etHexColor:"글자 색상 HEX", spinnerFont:"글꼴 선택",
  switchBgBox:"반투명 배경 박스", switchDeleteOriginal:"워터마크 후 원본 삭제",
  switchDailyReminder:"매일 리마인더", switchSaveSuccess:"기록 완료 알림",
  switchPdfComplete:"PDF 생성 알림", switchMissedDay:"기록이 없는 날 알림", switchInspectionReminder:"점검 알림",
};
const labels: Record<string, string> = {
  btnBack: "뒤로",
  btnEdit: "수정",
  btnDelete: "삭제",
  btnRename: "이름 변경",
  btnShare: "공유",
  btnMore: "더보기",
  btnProjectMore: "현장 관리",
  btnOpenOriginal: "원본 열기",
  btnAddRecord: "기록 추가",
  ivDragHandle: "순서 변경",
  btnSearch: "검색",
};

type Node = {
  key: number;
  name: string;
  kind: string;
  label?: string;
  fieldId?: string;
  text?: string;
  size?: number;
  value?: string | number | boolean;
  children?: Node[];
  suggestions?: string[];
  options?: string[];
  enabled: boolean;
  horizontal?: boolean;
  selected?: boolean;
  interactive?: boolean;
  long?: boolean;
  click?: boolean;
  grid?: number;
  prev?: boolean;
  next?: boolean;
  lines?: boolean;
  numeric?: boolean;
  max?: number;
  hint?: string;
  error?: string;
  src?: string;
};
type Model = { screen: string; theme: AppearanceKey; systemDark?: boolean; nativeTrashConfirmation?: boolean; nativeWatermarkPreview?: boolean; root: Node };
type Bridge = {
  ready(): void;
  back(): void;
  change(id: number, event: string, value: string): void;
};
declare global {
  interface Window {
    SiteboardForm: Bridge;
    showPage?: (model: Model) => void;
  }
}
const bridge = window.SiteboardForm;
const send = (node: Node, event: string, value = "") =>
  bridge.change(node.key, event, value);
const slots: Record<string, string[]> = {
  Sub: [
    "ivPhotoPreview",
    "layoutPhotoPlaceholder",
    "tvPhotoState",
    "btnCamera",
    "btnGallery",
    "containerFields",
    "btnExtraFields",
    "layoutExtraFields",
    "btnApplyTemplate",
    "btnMore",
    "btnSaveKeepPhoto",
    "layoutLoading",
  ],
  Detail: [
    "ivDetailImage",
    "tvDetailTitle",
    "tvDetailDate",
    "tvDetailLocation",
    "layoutDesc",
    "layoutDetailLocation",
    "layoutMemo",
    "containerExtraFields",
    "btnOpenOriginal",
    "btnShare",
    "btnEdit",
    "btnDelete",
  ],
  FieldSettings: ["layoutFieldHeader", "btnAddField", "rvFields"],
  CloudBackup: [
    "layoutSignedOut",
    "layoutSignedIn",
    "layoutUpload",
    "layoutBackupList",
    "layoutFolderSetting",
  ],
};
function indexNodes(node: Node, result: Map<string, Node>) {
  if (node.name) result.set(node.name, node);
  node.children?.forEach((child) => indexNodes(child, result));
}

function Field({ node, caption }: { node: Node; caption: string }) {
  const input = useRef<HTMLInputElement | HTMLTextAreaElement>(null);
  const value = String(node.value ?? "");
  useEffect(() => {
    if (input.current && document.activeElement !== input.current)
      input.current.value = value;
  }, [value]);
  const props = {
    id: `field-${node.key}`,
    defaultValue: value,
    placeholder: node.hint || (caption.includes("위치") ? "예: 101동 3층 동측" : undefined),
    "aria-label": caption || node.hint || "입력",
    "aria-invalid": Boolean(node.error),
    "aria-describedby": node.error ? `error-${node.key}` : undefined,
    disabled: !node.enabled,
    inputMode: node.numeric ? ("numeric" as const) : undefined,
    onInput: (event: React.FormEvent<HTMLInputElement | HTMLTextAreaElement>) =>
      send(node, "input", event.currentTarget.value),
  };
  const list = `sites-${node.key}`;
  return (
    <>
      {node.lines ? (
        <Textarea autosize minRows={2} {...props} ref={input as React.Ref<HTMLTextAreaElement>} />
      ) : (
        <TextInput
          {...props}
          ref={input as React.Ref<HTMLInputElement>}
          list={node.suggestions?.length ? list : undefined}
        />
      )}
      {!!node.suggestions?.length && (
        <datalist id={list}>
          {node.suggestions.map((value) => (
            <option key={value} value={value} />
          ))}
        </datalist>
      )}
      {node.error && <small className="error" id={`error-${node.key}`}>{node.error}</small>}
    </>
  );
}
function ComposerField({ node, label }: { node: Node; label: string }) {
  const input = useRef<HTMLInputElement | HTMLTextAreaElement>(null);
  const value = String(node.value ?? "");
  useEffect(() => {
    if (input.current && document.activeElement !== input.current) input.current.value = value;
  }, [value]);

  const list = node.suggestions?.length ? `sites-${node.key}` : undefined;
  const fieldId = `field-${node.key}`;
  const required = label.endsWith(" · 필수");
  const fieldName = label.replace(/ · (필수|선택)$/, "");
  const props = {
    id: fieldId, defaultValue: value, required, disabled: !node.enabled,
    enterKeyHint: node.lines ? "enter" as const : "next" as const,
    onKeyDown: (event:React.KeyboardEvent<HTMLInputElement|HTMLTextAreaElement>)=>{
      if(node.lines || event.key!=="Enter" || event.nativeEvent.isComposing) return;
      event.preventDefault();
      const fields=Array.from(document.querySelectorAll<HTMLInputElement|HTMLTextAreaElement>(".composerField :is(input,textarea):enabled")).filter(el=>el.offsetHeight>0);
      const next=fields[fields.indexOf(event.currentTarget)+1];
      if(next) next.focus(); else event.currentTarget.blur();
    },
    error: node.error || undefined, size: "md", variant: "filled",
    leftSection: node.lines ? undefined : <Icon name={label.includes("위치") ? "location" : label.includes("현장") ? "sites" : "edit"}/>,
    placeholder: label.includes("위치") ? "예: 101동 3층 동측" : node.hint === fieldName ? "" : node.hint,
    onInput: (event: React.FormEvent<HTMLInputElement | HTMLTextAreaElement>) =>
      send(node, "input", event.currentTarget.value),
  };
  return <div className="composerField">
    <label htmlFor={fieldId}>{fieldName}{required && <strong>필수</strong>}</label>
    {node.lines
      ? <Textarea {...props} ref={input as React.Ref<HTMLTextAreaElement>} autosize minRows={2} />
      : <TextInput {...props} ref={input as React.Ref<HTMLInputElement>} list={list}
          inputMode={node.numeric ? "numeric" : undefined} />}
    {list && <datalist id={list}>{node.suggestions?.map(option => <option key={option} value={option} />)}</datalist>}
  </div>;
}

type Renderer = {
  screen: string;
  title: string;
  zoom: (src: string, index?: number) => void;
  fieldEdges?: {first?:Node;last?:Node};
  confirmDelete: (node: Node) => void;
};
function Control({ node: n, renderer }: { node: Node; renderer: Renderer }) {
  if (n.name === "btnBack" || (n.kind === "text" && n.text === renderer.title))
    return null;
  const setting = settingsScreens.has(renderer.screen);
  const name = n.name,
    caption = n.label || labels[name] || n.text || settingsLabels[name] || "";
  const attrs = {
    "data-key": n.key,
    "data-name": name || undefined,
    onContextMenu: n.long
      ? (event: React.MouseEvent) => {
          event.preventDefault();
          send(n, "hold");
        }
      : undefined,
  };
  const classes = (...names: (string | boolean | undefined)[]) =>
    [...names, n.selected && "selected"].filter(Boolean).join(" ");
  const tap = () => send(n, "tap");
  if (name === "ivDragHandle")
    return (
      <div {...attrs} className="actions">
        <button onClick={() => send(n, "move", "up")}>위로</button>
        <button onClick={() => send(n, "move", "down")}>아래로</button>
      </div>
    );
  const actions = {
    btnCamera: "camera", btnGallery: "gallery", btnEdit: "edit", btnDelete: "delete",
    btnAgree: "check", btnAddField: "add", btnRename: "edit", btnSaveFolder: "check",
    btnOpenOriginal: "gallery", btnSaveInspection: "check", btnOpenInspectionCalendar: "date",
    btnSaveSettings: "check", btnUpload: "backup", btnSignIn: "cloud",
    btnDriveExportSettings: "backup", btnDriveImportSettings: "cloud",
    btnRefreshList: "cloud", btnShare: "share", btnMore: "more", btnSearch: "search", btnProjectMore: "settings",
  } as const;
  const actionIcon = actions[name as keyof typeof actions];
  const buttonText = n.text || caption || "선택";
  if (renderer.screen === "Sub" || renderer.screen === "BatchEdit") {
    const labels = {
      btnCamera: [n.text || "사진 촬영", "camera"],
      btnGallery: ["앨범", "gallery"],
      btnApplyTemplate: ["템플릿", "templates"],
      btnSaveKeepPhoto: ["기록 저장", "check"],
      btnApplyAll: ["모든 사진에 적용", "check"],
      btnDetailSettings: ["상세 설정", "settings"],
    } as const;
    const action = labels[name as keyof typeof labels];
    if (action) return <Button {...attrs} type="button" disabled={!n.enabled} onClick={tap}
      leftSection={<Icon name={action[1]} />}>{action[0]}</Button>;
  }
  switch (n.kind) {
    case "group": {
      if (renderer.screen === "CloudBackup" && name === "layoutSignedIn") {
        const account = n.children?.find(child => child.name === "tvDisplayName");
        const signOut = n.children?.find(child => child.name === "btnSignOut");
        if (account?.text && signOut) return <section {...attrs} className="driveAccount">
          <Icon name="cloud"/><div><small>연결된 계정</small><b>{account.text}</b></div>
          <button type="button" onClick={()=>send(signOut,"tap")} disabled={!signOut.enabled}>로그아웃</button>
        </section>;
      }
      const [label, input] = n.children ?? [];
      const drag = n.children?.find(child => child.name === "ivDragHandle");
      if (renderer.screen === "FieldSettings" && drag) {
        const row = new Map<string, Node>();
        indexNodes(n, row);
        const fieldLabel = row.get("tvFieldLabel")?.text || "입력 항목";
        const order = row.get("tvFieldIndex")?.text;
        const status = row.get("tvFieldStatus")?.text;
        const enabled = row.get("switchEnabled");
        const controls = ["btnRename", "btnDelete"].map(name => row.get(name));
        return <section className="fieldSettingCard" id={"setting-"+n.key} tabIndex={-1} aria-label={fieldLabel}>
          <div className="fieldSettingHeading">
            {order && <span className="fieldNumber">{order}</span>}
            <div><b>{fieldLabel}</b><small>{[status,enabled && (enabled.value?"표시 중":"숨김")].filter(Boolean).join(" · ")}</small></div>
            {enabled && <Switch size="md" role="switch"
              aria-label={`${fieldLabel} 표시`} checked={Boolean(enabled.value)} disabled={!enabled.enabled}
              onChange={() => send(enabled, "tap")} />}
          </div>
          <div className="fieldSettingActions">
            <button type="button" disabled={renderer.fieldEdges?.first===n} aria-label={`${fieldLabel} 위로 이동`} onClick={() => send(drag, "move", "up")}><Icon name="up" /></button>
            <button type="button" disabled={renderer.fieldEdges?.last===n} aria-label={`${fieldLabel} 아래로 이동`} onClick={() => send(drag, "move", "down")}><Icon name="down" /></button>
            {controls.map(child => child && <Control key={child.key} node={child} renderer={renderer} />)}
          </div>
        </section>;
      }
      const isTemplateCard = renderer.screen === "TemplateManager" && templateCard(n);
      if (renderer.screen === "TemplateManager" && n.children?.some(templateCard)) {
        return <TemplateList node={n} renderer={renderer}/>;
      }
      if ((renderer.screen === "Sub" || renderer.screen === "BatchEdit") && n.children?.length === 2 && label?.kind === "text" && input?.kind === "input" && label.text) {
        return <ComposerField key={input.key} node={input} label={label.text} />;
      }
      return (
        <div
          {...attrs}
          className={classes(
            "group",
            setting && n.children?.some(child => child.kind === "text" &&
              ((renderer.screen === "WatermarkSettings" && !!watermarkSections[child.text || ""]) ||
                child.text === "백업 포함 항목")) && "settingPanel",
            n.horizontal && "horizontal",
            n.click && "clickRow",
            isTemplateCard && "templateCard",
            (n.grid ?? 0) > 1 && "grid",
          )}
          role={n.click ? "button" : undefined}
          tabIndex={n.click ? 0 : undefined}
          aria-label={n.click && caption ? caption : undefined}
          onClick={
            n.click
              ? (event) => {
                  if (
                    (event.target as Element).closest(
                      "button,input,textarea,select,[role=button]",
                    ) === event.currentTarget
                  )
                    tap();
                }
              : undefined
          }
          onKeyDown={
            n.click
              ? (event) => {
                  if (
                    event.target === event.currentTarget &&
                    ["Enter", " "].includes(event.key)
                  ) {
                    event.preventDefault();
                    tap();
                  }
                }
              : undefined
          }
        >
          {n.children?.map((child) => (
            <Control key={child.key} node={child} renderer={renderer} />
          ))}
          {renderer.screen === "TemplateManager" && n.long && <button onClick={() => send(n, "hold")}>삭제</button>}
          {(n.prev || n.next) && (
            <div className="pages">
              {n.prev && (
                <button onClick={() => send(n, "page", "prev")}>
                  이전 항목
                </button>
              )}
              {n.next && (
                <button onClick={() => send(n, "page", "next")}>
                  다음 항목
                </button>
              )}
            </div>
          )}
        </div>
      );
    }
    case "text": {
      if (name === "tvTemplateEmpty" || name === "tvNoBackups" || name === "tvInspectionEmpty") {
        const icon = name === "tvTemplateEmpty" ? "templates" : name === "tvNoBackups" ? "cloud" : "date";
        return <div {...attrs} className="emptyCollection"><Icon name={icon} /><p>{n.text}</p></div>;
      }
      const translated = renderer.screen === "WatermarkSettings" ? watermarkSections[n.text || ""] : undefined;
      if (!n.text || (renderer.screen === "FieldSettings" && n.text === "입력 항목 설정") ||
          (renderer.screen === "WatermarkSettings" && n.text === "워터마크 상세 설정") ||
          (!translated && (n.text === "PRO" && setting || (!name && renderer.screen !== "Detail" && /^[A-Z][A-Z &·]{3,}$/.test(n.text))))) return null;
      const text = translated || (
        renderer.screen === "FieldSettings"
          ? n.text.replace(
              "드래그로 순서를 바꾸세요",
              "위로·아래로 순서를 바꾸세요",
            )
          : n.text);
      const size = n.size ?? 16;
      const Tag = translated || size >= 21 ? "h2" : size >= 17 ? "h3" : "p";
      return (
        <Tag {...attrs} className={classes(!translated && size < 15 && "small")}>
          {text}
        </Tag>
      );
    }
    case "input":
      return (
        <div {...attrs} className={classes("field")}>
          <Field node={n} caption={caption} />
        </div>
      );
    case "select":
      return (
        <select
          {...attrs}
          aria-label={caption || n.options?.[Number(n.value)] || "선택"}
          disabled={!n.enabled}
          value={String(n.value ?? 0)}
          onChange={(e) => send(n, "option", e.currentTarget.value)}
        >
          {n.options?.map((option, i) => (
            <option key={i} value={i}>
              {option}
            </option>
          ))}
        </select>
      );
    case "check": {
      if (!n.interactive && !caption)
        return n.value ? <span {...attrs}>선택됨</span> : null;
      const radio = renderer.screen === "WatermarkSettings" && /^rb(Top|Bottom|Left|Right)$/.test(name);
      const toggle = setting && (/^switch/.test(name) || name === "autoBackup");
      if (toggle) return <Switch {...attrs} role="switch" className="check" label={n.text} labelPosition="left"
        aria-label={caption || "사용 여부"} checked={Boolean(n.value)} disabled={!n.enabled} onChange={tap} size="md" />;
      return <label {...attrs} className={classes("check", radio && "positionChoice")}>
        <input type={radio ? "radio" : "checkbox"}
          name={radio ? (/Top|Bottom/.test(name) ? "vertical" : "horizontal") : undefined}
          checked={Boolean(n.value)} disabled={!n.enabled}
          aria-label={caption || "사용 여부"} onChange={tap} />
        {n.text}
      </label>;
    }
    case "range":
      return (
        <input
          {...attrs}
          type="range"
          max={n.max}
          value={String(n.value ?? 0)}
          aria-label={name === "seekbarOpacity" ? "배경 불투명도" : caption || "값 조정"}
          disabled={!n.enabled}
          onChange={(e) => send(n, "range", e.currentTarget.value)}
        />
      );
    case "progress":
      return <progress {...attrs} aria-label="처리 중" />;
    case "image": {
      if (!n.src) return null;
      const large =
        /photo|preview|detailimage|thumbnail|thumb|theme/i.test(name) ||
        (!name && renderer.screen === "AppearanceSettings");
      if (name === "ivDetailImage")
        return (
          <button
            {...attrs}
            className="photo"
            aria-label="사진 확대"
            onClick={() => renderer.zoom(n.src!)}
          >
            <img src={n.src} alt={caption} className="media" />
            <span className="detailZoom"><Icon name="search" /> 확대</span>
          </button>
        );
      return (
        <img
          {...attrs}
          src={n.src}
          alt={caption}
          className={classes(large ? "media" : "mini")}
        />
      );
    }
    default:
      return (
        <Button
          {...attrs}
          variant="default"
          leftSection={actionIcon && <Icon name={actionIcon} />}
          type="button"
          aria-label={n.label || undefined}
          disabled={!n.enabled}
          className={classes(
            n.kind === "imageButton" && "iconBtn",
            /SaveKeepPhoto|btnSignIn|btnApplyTheme|btnUpload|btnAgree|btnSaveSchedule|btnSaveSettings|btnExportCsv|btnSaveInspection/.test(
              name,
            ) && "primary",
            ((renderer.screen === "TemplateManager" && n.text === "템플릿 만들기") ||
              (renderer.screen === "FieldSettings" && n.text?.includes("항목 추가"))) && "primary",
            (/delete/i.test(name) || buttonText === "삭제") && "danger",
          )}
          onClick={
            name === "btnDelete" && renderer.screen === "Detail"
              ? () => renderer.confirmDelete(n)
              : tap
          }
        >
          {name === "btnAddField" ? buttonText.replace(/^\+\s*/, "") : buttonText}
        </Button>
      );
  }
}
function RecordDetail({ nodes, renderer }: { nodes: Node[]; renderer: Renderer }) {
  const byName = new Map(nodes.map(node => [node.name, node]));
  const control = (name: string) => {
    const node = byName.get(name);
    return node && <Control node={node} renderer={renderer} />;
  };
  const location = byName.get("tvDetailLocation")?.text?.trim();
  const showLocation = location && !/^(GPS 위치 미입력|GPS 오류|GPS 신호 없음|주소 변환 실패|위치 조작 감지됨)$/.test(location);
  const dates = byName.get("tvDetailDate")?.text?.split("\n").filter(Boolean) ?? [];
  return <article className="recordDetail">
    {control("ivDetailImage")}
    <Paper component="section" className="detailMetadata" aria-label="기록 정보">
      <div role="heading" aria-level={2} className="detailSite"><Icon name="sites" />{control("tvDetailTitle")}</div>
      {dates.length > 0 && <dl className="detailDates">
        {dates.map((row, index) => {
          const delimiter = row.indexOf(" · ");
          return <div key={index}>
            <dt><Icon name={index?"edit":"date"}/>{delimiter < 0 ? "등록일" : row.slice(0, delimiter)}</dt>
            <dd>{delimiter < 0 ? row : row.slice(delimiter + 3)}</dd>
          </div>;
        })}
      </dl>}
      {showLocation && control("tvDetailLocation")}
    </Paper>
    <section className="detailBody" aria-label="작업 정보">
      {(["layoutDesc", "layoutDetailLocation", "layoutMemo", "containerExtraFields"] as const).map(name => {
        const icons = { layoutDesc: "records", layoutDetailLocation: "location", layoutMemo: "edit", containerExtraFields: "fields" } as const;
        return byName.has(name) && <div className="detailField" key={name}><Icon name={icons[name]} />{control(name)}</div>;
      })}
    </section>
    {(byName.has("btnOpenOriginal") || byName.has("btnDelete")) &&
      <div className="recordTools">{control("btnOpenOriginal")}{control("btnDelete")}</div>}
    <footer className="recordBar">{control("btnEdit")}{control("btnShare")}</footer>
  </article>;
}

function Composer({ nodes, renderer, nativeWatermarkPreview }: { nodes: Node[]; renderer: Renderer; nativeWatermarkPreview?: boolean }) {
  const control = (name: string) => {
    const node = nodes.find((entry) => entry.name === name);
    return node && <Control key={node.key} node={node} renderer={renderer} />;
  };
  const saving = nodes.some((node) => node.name === "layoutLoading");
  const photo = control("ivPhotoPreview");
  const photoStatus = nodes.find(node => node.name === "tvPhotoState")?.text;
  const defaultPhotoStatus = !photoStatus || photoStatus === "사진을 찍거나 기기에서 불러오세요";
  const save = nodes.find(node => node.name === "btnSaveKeepPhoto");
  const step=save?.enabled?2:photo?1:0;
  const preview=useRef<HTMLElement>(null);
  const hasPhoto=!!photo;
  const fields=useRef<HTMLElement>(null);
  useEffect(()=>{
    if(hasPhoto && preview.current)preview.current.scrollIntoView({block:"nearest"});
  },[hasPhoto]);
  return (
    <>
      <ol className="writePath" aria-label="작성 진행 단계">
        {["작업 정보","사진 확인","저장"].map((label,index)=>
          <li key={label} aria-current={step===index?"step":undefined}>
            <span>{index<step?<Icon name="check"/>:index+1}</span>{label}
          </li>)}
      </ol>
      <section ref={fields} tabIndex={-1} className="composerPanel" aria-labelledby="fields-heading">
        <div className="composerHeading">
          <h2 id="fields-heading">작업 정보</h2>
          {control("btnApplyTemplate")}
        </div>
        {control("containerFields")}
        {control("btnExtraFields")}
        {control("layoutExtraFields")}
      </section>
      {(photo || !defaultPhotoStatus) && <section ref={preview} className="composerPanel photoReview" aria-labelledby="photo-heading">
        <div className="composerHeading"><h2 id="photo-heading"><Icon name="gallery" />현장 사진</h2>
          <button className="returnFields" onClick={()=>{
            fields.current?.focus({preventScroll:true});
            fields.current?.scrollIntoView({block:"start"});
          }}><Icon name="up"/>정보 수정</button></div>
        {photo ? <figure className="composerPhoto">
          <div className="composerPhotoImage">{photo}</div>
          <figcaption>{nativeWatermarkPreview ? "워터마크 미리보기" : "선택한 사진 · 워터마크는 저장할 때 적용됩니다."}</figcaption>
        </figure> : null}
        {!defaultPhotoStatus && <div className="composerPhotoStatus" aria-live="polite">{control("tvPhotoState")}</div>}
      </section>}
      <div className={save?.enabled ? "composerFooter canSave" : "composerFooter"}>
        {saving && <div role="status">{control("layoutLoading")}</div>}
        <div className="composerActions">{control("btnCamera")}{control("btnGallery")}</div>
        {save?.enabled && control("btnSaveKeepPhoto")}
      </div>
    </>
  );
}

const positions = ["왼쪽 위", "가운데 위", "오른쪽 위", "왼쪽 중앙", "중앙", "오른쪽 중앙", "왼쪽 아래", "가운데 아래", "오른쪽 아래"];

function BatchComposer({ nodes, renderer }: { nodes: Map<string, Node>; renderer: Renderer }) {
  const [anchor, chooseAnchor] = useState<string>();
  const [theme, chooseTheme] = useState<string>();
  const control = (name: string) => {
    const node = nodes.get(name);
    return node && <Control key={node.key} node={node} renderer={renderer} />;
  };
  const photos = nodes.get("layoutThumbnails")?.children?.filter(item=>item.src) ?? [];
  function move(id:string){
    const el=document.getElementById(id);
    el?.focus({preventScroll:true});
    el?.scrollIntoView({block:"start"});
  }
  return <>
    <nav className="batchJump" aria-label="일괄 등록 항목">
      <button onClick={()=>move("batchPhotos")}>사진</button>
      <button onClick={()=>move("batchInfo")}>작업 정보</button>
      <button onClick={()=>move("batchBoard")}>워터마크</button>
    </nav>
    <section className="composerPanel" id="batchPhotos" tabIndex={-1}>
      <div className="composerHeading"><h2><Icon name="gallery" />선택한 사진</h2>{control("tvPhotoCount")}</div>
      <div className="batchPhotos">{photos.map((photo, index) => photo.src &&
        <button key={photo.key} type="button" aria-label={`사진 ${index + 1} 확대`} onClick={() => renderer.zoom(photo.src!,index)}>
          <img src={photo.src} alt="" /><span>{index+1}</span>
        </button>)}</div>
    </section>
    <section className="composerPanel" id="batchInfo" tabIndex={-1}>
      <div className="composerHeading"><h2><Icon name="edit" />공통 기록 정보</h2></div>
      {control("batchFields")}
    </section>
    <section className="composerPanel batchBoard" id="batchBoard" tabIndex={-1}>
      <div className="composerHeading"><h2><Icon name="settings" />워터마크</h2>{control("btnDetailSettings")}</div>
      <div className="batchStyles">{[0,1,2,3].map(index => {
        const option = nodes.get("layoutTheme" + index);
        return option && <button type="button" key={option.key} disabled={!option.enabled}
          aria-pressed={theme ? theme === option.name : option.selected}
          onClick={() => { chooseTheme(option.name); send(option, "tap"); }}>
          {control("ivThemePreview" + index)}{nodes.get("tvThemeLabel" + index)?.text}
        </button>;
      })}</div>
      <h3>표시 위치</h3>
      <div className="batchAnchors">{positions.map((label, index) => {
        const option = nodes.get("anchor" + index);
        return option && <button key={option.key} type="button" disabled={!option.enabled}
          aria-pressed={anchor ? anchor === option.name : option.selected}
          onClick={() => { chooseAnchor(option.name); send(option, "tap"); }}>{label}</button>;
      })}</div>
      <div className="composerHeading"><h3>배경 불투명도</h3>{control("tvOpacityValue")}</div>
      {control("seekbarOpacity")}
    </section>
    <div className="composerFooter">
      {nodes.has("layoutLoading") && <div role="status">{control("layoutLoading")}</div>}
      {control("btnApplyAll")}
    </div>
  </>;
}

function ListSearch({label,query,onChange,count}:{label:string;query:string;onChange:(value:string)=>void;count:number}) {
  const ref = useRef<HTMLInputElement>(null);
  return <div className="listSearch">
    <TextInput type="search" ref={ref} aria-label={label} placeholder={label} value={query} size="md"
      leftSection={<Icon name="search"/>} rightSectionWidth={48}
      rightSection={query ? <button type="button" aria-label="검색어 지우기" onClick={()=>{onChange("");ref.current?.focus()}}><Icon name="close"/></button> : null}
      onChange={event=>onChange(event.currentTarget.value)}/>
    {query && <small role="status">{count ? "검색 결과 "+count+"건" : "일치하는 항목이 없습니다."}</small>}
  </div>;
}
function matchesRow(row:Node,query:string) {
  const text=(row.children??[]).filter(n=>n.kind==="text").map(n=>n.text).join(" ").toLocaleLowerCase().normalize();
  return query.trim().toLocaleLowerCase().normalize().split(/\s+/).every(term=>text.includes(term));
}
function templateCard(node:Node) {
  return node.kind==="group" && node.children?.some(n=>n.text==="수정") && node.children.some(n=>n.text==="삭제");
}
function TemplateList({node,renderer}:{node:Node;renderer:Renderer}) {
  const [query,setQuery]=useState("");
  const children=node.children??[];
  const [sorted,setSorted]=useState(false);
  const cards=children.filter(templateCard);
  const title=(node:Node)=>node.children?.find(child=>child.kind==="text")?.text||"";
  if(sorted)cards.sort((a,b)=>title(a).localeCompare(title(b),"ko",{numeric:true}));
  let index=0;
  const visible=children.map(row=>templateCard(row)?cards[index++]:row)
    .filter(row=>!templateCard(row)||matchesRow(row,query));
  return <div className="group templateList" data-name={node.name}>
    <ListSearch label="템플릿 이름, 내용 검색" query={query} onChange={setQuery} count={visible.filter(templateCard).length}/>
    {cards.length>1 && <div className="templateOrder">
      <b>내 템플릿 {visible.filter(templateCard).length}개</b>
      <button aria-pressed={sorted} onClick={()=>setSorted(!sorted)}>이름순 {sorted && <Icon name="check"/>}</button>
    </div>}
    {visible.map(child=><Control key={child.key} node={child} renderer={renderer}/>)}
  </div>;
}

// Older Android hosts remove all rows while the Drive request is in flight.
function DriveList({node,renderer}: {node:Node; renderer:Renderer}) {
  const items = node.children?.find(child => child.name === "containerBackupItems" && child.children?.length);
  const message = node.children?.find(child => child.name === "tvNoBackups")?.text;
  const empty = !!message && message.includes("저장된 백업이 없습니다");
  const [previous, setPrevious] = useState<Node>();
  useEffect(() => {
    if (items || empty) setPrevious(items);
  }, [items,empty]);
  const rows = items ?? (empty ? undefined : previous);
  const pending = !items && !message;
  const [query,setQuery]=useState("");
  const results=rows?.children?.filter(row=>matchesRow(row.children?.[0]??row,query))??[];
  return <section data-name="layoutBackupList" className="group" aria-label="Drive 백업 목록">
    {node.children?.filter(child => !["containerBackupItems","tvNoBackups"].includes(child.name))
      .map(child => <Control key={child.key} node={child} renderer={renderer} />)}
    {pending && <div className="driveProgress" role="status">{rows ? "백업 목록 업데이트 중…" : "백업 목록 불러오는 중…"}</div>}
    {message && <p role="status" className="driveMessage">{message}{rows && " 이전 목록을 표시합니다. 다시 새로고침해 주세요."}</p>}
    {rows && <ListSearch label="백업 날짜, 파일명 검색" query={query} onChange={setQuery} count={results.length}/>}
    {rows && <div inert={!items} className="driveRows" aria-busy={pending}>
      {results.map(row => {
        const [info,restore,remove] = row.children ?? [];
        const [file,stamp] = info?.children ?? [];
        if (!stamp?.text || restore?.text!=="복원" || remove?.text!=="삭제")
          return <Control key={row.key} node={row} renderer={renderer}/>;
        const title = stamp.text;
        return <div key={row.key} className="snapshot">
          <div><strong>{title}</strong>{row===rows.children?.[0] && <span>최신</span>}</div>
          <small title={file.text}>{file.text?.split(/(?<=_)/).map((part,i)=><Fragment key={i}>{part}<wbr/></Fragment>)}</small>
          <div className="snapshotActions">
            <button type="button" aria-label={title+" 백업 복원"} disabled={!items || !restore.enabled} onClick={()=>send(restore,"tap")}>복원</button>
            <button type="button" aria-label={title+" 백업 삭제"} disabled={!items || !remove.enabled} onClick={()=>send(remove,"tap")}><Icon name="delete"/></button>
          </div>
        </div>;
      })}
    </div>}
  </section>;
}

function FormPage() {
  useKeyboardVisibility();
  const [model, setModel] = useState<Model>();
  const [photo, setPhoto] = useState("");
  const [index,setIndex]=useState<number>();
  const pointer=useRef<{x:number;y:number}|null>(null);
  const [removal, setRemoval] = useState<Node>();
  const zoom = useRef<HTMLDialogElement>(null);
  const confirmation = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    window.showPage = setModel;
    bridge?.ready();
    return () => {
      delete window.showPage;
    };
  }, []);
  useEffect(() => {
    if (model) applyAppearance(model.theme, model.systemDark);
  }, [model?.theme, model?.systemDark]);
  const screen = model?.screen ?? "";
  useLayoutEffect(()=>{window.scrollTo(0,0)},[screen]);
  if (!bridge) return <main><h1>사이트보드</h1><p>이 화면은 사이트보드 Android 앱에서 열 수 있습니다.</p><a href="./">웹 화면 미리보기</a></main>;

  const settingsScreen = settingsScreens.has(screen);
  const writing = screen === "Sub" || screen === "BatchEdit";
  const byName = new Map<string, Node>();
  if (model) indexNodes(model.root, byName);
  const album=screen==="BatchEdit" ? byName.get("layoutThumbnails")?.children?.filter(item=>item.src)??[] : [];
  const paging=index!==undefined && album.length>1 && index<album.length;
  function slide(step:number){
    if(paging && index!==undefined && album[index+step])setIndex(index+step)
  }
  const title =
    (screen === "Sub" && byName.get("tvHeader")?.text) ||
    titles[screen] ||
    "사이트보드";
  const nodes =
    slots[screen]?.flatMap((name) => byName.get(name) ?? []) ??
    (model ? [model.root] : []);
  const fieldList = screen==="FieldSettings" ? byName.get("rvFields") : undefined;
  const fieldRows = fieldList?.children?.filter(row=>row.children?.some(child=>child.name==="ivDragHandle")) ?? [];
  const visibleFields=fieldRows.flatMap(row=>{
    const fields=new Map<string,Node>();
    indexNodes(row,fields);
    const label=fields.get("tvFieldLabel")?.text;
    return label && fields.get("switchEnabled")?.value ? [{label,key:row.key}] : [];
  });
  const renderer: Renderer = {
    fieldEdges: fieldList && {
      first:fieldList.prev ? undefined : fieldRows[0],
      last:fieldList.next ? undefined : fieldRows[fieldRows.length-1]
    },
    screen,
    title,
    zoom: (src,position) => {
      setIndex(position);setPhoto(src);
      zoom.current?.showModal();
    },
    confirmDelete: (node) => {
      if (model?.nativeTrashConfirmation) { send(node, "tap"); return; }
      setRemoval(node);
      confirmation.current?.showModal();
    },
  };
  return (
    <UiProvider mode={model?.theme} systemDark={model?.systemDark}>
      <header className={writing ? "composerHeader" : settingsScreen ? "settingsFormBar" : undefined}>
        <button
          type="button"
          id="back"
          aria-label="뒤로"
          onClick={() => bridge.back()}
        >
          <Icon name="back" />
        </button>
        <h1>{screen === "Sub" && title === "새 기록" ? "기록 작성" : title}</h1>
        {screen === "Sub" && byName.get("btnMore") && <button type="button" className="composerMore" aria-label="기록 도구"
          onClick={() => send(byName.get("btnMore")!, "tap")}><Icon name="more" /></button>}
      </header>
      {writing && <button className="finishTyping" type="button" onPointerDown={e=>e.preventDefault()} onClick={()=>{
        if(document.activeElement instanceof HTMLElement) document.activeElement.blur();
      }}>입력 완료</button>}
      <main data-screen={screen} aria-busy={!model} className={writing ? "composer" : settingsScreen ? "settingsForm" : undefined}>
        {fieldRows.length>0 && <section className="orderPanel">
          <div className="fieldsSummary">
            <b>{fieldList?.prev || fieldList?.next ? "이 페이지 표시 순서" : "기록에 표시할 순서"}</b>
            <span role="status">{visibleFields.length} / {fieldRows.length}개</span>
          </div>
          <nav aria-label="표시 항목으로 이동">
            {visibleFields.map(({key,label},i)=><button key={key} onClick={()=>{
              const target=document.getElementById("setting-"+key);
              target?.focus({preventScroll:true});
              target?.scrollIntoView({block:"center"});
            }}>{i+1}　{label}</button>)}
            {!visibleFields.length && <small>표시할 항목을 켜 주세요.</small>}
          </nav>
        </section>}
        {guides[screen] && !fieldRows.length && <div className="pageGuide"><Icon name={guides[screen][0]}/><p>{guides[screen][1]}</p></div>}
        {screen === "Sub" ? <Composer nodes={nodes} renderer={renderer} nativeWatermarkPreview={model?.nativeWatermarkPreview} />
          : screen === "BatchEdit" ? <BatchComposer nodes={byName} renderer={renderer} />
          : screen === "Detail" ? <RecordDetail nodes={nodes} renderer={renderer} />
          : nodes.map(node => screen === "CloudBackup" && node.name === "layoutBackupList"
            ? <DriveList key={JSON.stringify([byName.get("tvDisplayName")?.text,byName.get("etFolderName")?.value])}
                node={node} renderer={renderer}/>
            : <Control key={node.key} node={node} renderer={renderer} />)}
      </main>
      <dialog id="zoom" aria-label="사진 확대" ref={zoom} onKeyDown={event=>{
        if(event.key==="ArrowLeft")slide(-1);
        if(event.key==="ArrowRight")slide(1);
      }} onClose={()=>{setIndex(undefined);setPhoto("")}}>
        <img src={(paging?album[index!].src:photo)||undefined} alt="확대한 현장 사진"
          onTouchStart={event=>{
            const touch=event.touches[0];
            pointer.current=event.touches.length===1?{x:touch.clientX,y:touch.clientY}:null;
          }}
          onTouchEnd={event=>{
            const start=pointer.current;pointer.current=null;
            if(!start || event.touches.length || (window.visualViewport?.scale??1)>1)return;
            const end=event.changedTouches[0],dx=end.clientX-start.x;
            if(Math.abs(dx)>48 && Math.abs(dx)>Math.abs(end.clientY-start.y)*1.5)slide(dx>0?-1:1);
          }}/>
        <div className="albumPager">
          {paging && index!==undefined && <>
            <button aria-label="이전 사진" disabled={!index} onClick={()=>slide(-1)}><Icon name="back"/></button>
            <span role="status">{index+1} / {album.length}</span>
            <button aria-label="다음 사진" disabled={index+1===album.length} onClick={()=>slide(1)}><Icon name="right"/></button>
          </>}
          <button onClick={()=>zoom.current?.close()}>닫기</button>
        </div>
      </dialog>
      <dialog aria-labelledby="delete-record-title" ref={confirmation}>
        <h2 id="delete-record-title">이 기록을 삭제할까요?</h2>
        <p>원본 사진은 갤러리에 남습니다.</p>
        <button onClick={() => confirmation.current?.close()}>취소</button>
        <button
          onClick={() => {
            confirmation.current?.close();
            if (removal) send(removal, "tap");
          }}
        >
          삭제
        </button>
      </dialog>
    </UiProvider>
  );
}
createRoot(document.querySelector("#app")!).render(<FormPage />);
