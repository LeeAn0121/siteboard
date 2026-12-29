import { createTheme, MantineProvider } from "@mantine/core";
import { useColorScheme } from "@mantine/hooks";
import type { ReactNode } from "react";
import type { AppearanceKey } from "./appearance";

const theme = createTheme({
  fontFamily: "var(--system-font)",
  headings: { fontFamily: "var(--system-font)" },
  fontFamilyMonospace: "var(--system-font)",
  primaryColor: "indigo",
  defaultRadius: "md",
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
