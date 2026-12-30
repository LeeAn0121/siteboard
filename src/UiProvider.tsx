import { applyTextSize } from "./viewPreferences";
import { createTheme, MantineProvider } from "@mantine/core";
import { useColorScheme } from "@mantine/hooks";
import type { ReactNode } from "react";
import type { AppearanceKey } from "./appearance";

applyTextSize();
const theme = createTheme({
  fontFamily: "var(--system-font)",
  headings: { fontFamily: "var(--system-font)" },
  fontFamilyMonospace: "var(--system-font)",
  colors: {
    ocean: ["#eff4ff","#e6eeff","#d3e1ff","#b3ceff","#a1bfff","#6a91ec","#426cd4","#2349ad","#163e99","#142f69"],
  },
  primaryColor: "ocean",
  primaryShade: {light:7,dark:4},
  defaultRadius: "lg",
  focusRing: "auto",
});

export function UiProvider({ mode, systemDark, children }: {
  mode?: AppearanceKey;
  systemDark?: boolean;
  children: ReactNode;
}) {
  const system = useColorScheme();
  const dark = mode === "journal" || (mode !== "inspection" && (systemDark ?? (system === "dark")));
  return <MantineProvider theme={theme} forceColorScheme={dark ? "dark" : "light"} deduplicateCssVariables={false} withGlobalClasses={false}>
    {children}
  </MantineProvider>;
}
