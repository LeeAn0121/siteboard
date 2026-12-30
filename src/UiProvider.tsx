import { createTheme, MantineProvider } from "@mantine/core";
import { useColorScheme } from "@mantine/hooks";
import type { ReactNode } from "react";
import type { AppearanceKey } from "./appearance";

const theme = createTheme({
  fontFamily: "var(--system-font)",
  headings: { fontFamily: "var(--system-font)" },
  fontFamilyMonospace: "var(--system-font)",
  colors: {
    ocean: ["#f0f5ff","#e6eeff","#d3e1ff","#b7cfff","#94bbff","#618ff8","#3869df","#2354d1","#1945bc","#14368d"],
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
