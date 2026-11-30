// The installed Android app persists these three keys via its existing saveTheme action.
export const appearanceOptions = {
  inspection: { label: "라이트", description: "항상 밝은 화면" },
  journal: { label: "다크", description: "항상 어두운 화면" },
  notebook: { label: "시스템(자동)", description: "기기의 화면 설정을 따릅니다" },
} as const;
export type AppearanceKey = keyof typeof appearanceOptions;

export function applyAppearance(key: AppearanceKey, systemDark?: boolean) {
  const appearance = key === "journal" ? "dark" : key === "inspection" ? "light" : "system";
  document.documentElement.dataset.appearance = appearance === "system" && systemDark !== undefined
    ? (systemDark ? "dark" : "light")
    : appearance;
}
