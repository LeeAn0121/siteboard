import { createTheme, MantineProvider } from "@mantine/core";
import { useColorScheme } from "@mantine/hooks";
import type { ReactNode } from "react";
import type { AppearanceKey } from "./appearance";

const theme = createTheme({
  fontFamily: "var(--system-font)",
  headings: { fontFamily: "var(--system-font)" },
  fontFamilyMonospace: "var(--system-font)",
  colors: {
    ocean: ["#ecfbf6","#dcf5ee","#a7efdd","#82ead2","#60e0c5","#15ad98","#028376","#006d62","#00564e","#003f39"],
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
