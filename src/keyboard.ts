import { useEffect } from "react";

export function useKeyboardVisibility() {
  useEffect(() => {
    const viewport = window.visualViewport;
    if (!viewport) return;
    const root = document.documentElement;
    let width = window.innerWidth;
    let restingHeight = viewport.height;

    const update = () => {
      if (Math.abs(width - window.innerWidth) > 40) {
        width = window.innerWidth;
        restingHeight = viewport.height;
      }
      const editing = document.activeElement?.matches("textarea, input:not([type=checkbox],[type=range],[type=radio],[type=button],[type=date])");
      if (!editing && viewport.height > restingHeight) restingHeight = viewport.height;
      const keyboard = Boolean(editing && restingHeight - viewport.height > 110);
      root.toggleAttribute("data-keyboard", keyboard);
    };

    viewport.addEventListener("resize", update);
    document.addEventListener("focusin", update);
    document.addEventListener("focusout", update);
    return () => {
      viewport.removeEventListener("resize", update);
      document.removeEventListener("focusin", update);
      document.removeEventListener("focusout", update);
      root.removeAttribute("data-keyboard");
    };
  }, []);
}
