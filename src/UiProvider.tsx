import { createTheme, MantineProvider } from "@mantine/core";
import { useColorScheme } from "@mantine/hooks";
import type { ReactNode } from "react";
import type { AppearanceKey } from "./appearance";

const theme = createTheme({
  fontFamily: "var(--system-font)",
  headings: { fontFamily: "var(--system-font)" },
  fontFamilyMonospace: "var(--system-font)",
  colors: {
    ocean: ["#effbf6","#dcf4eb","#bcebd9","#8ee4c8","#73dfbf","#32b493","#14836d","#006959","#005044","#00382f"],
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
