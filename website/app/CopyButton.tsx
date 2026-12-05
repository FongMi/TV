"use client";

import { useState } from "react";

function copyFromSelection(text: string) {
  const previousFocus = document.activeElement;
  const field = document.createElement("textarea");
  field.value = text;
  field.readOnly = true;
  field.tabIndex = -1;
  field.style.cssText = "position:fixed;inset:0 auto auto 0;width:1px;height:1px;opacity:0";
  document.body.append(field);
  try {
    field.focus({ preventScroll: true });
    field.select();
    return document.execCommand("copy");
  } finally {
    field.remove();
    if (previousFocus instanceof HTMLElement) previousFocus.focus({ preventScroll: true });
  }
}

export function CopyButton({ text, label }: { text: string; label: string }) {
  const [status, setStatus] = useState<"idle" | "copying" | "copied" | "error">(
    "idle",
  );

  async function copy() {
    setStatus("copying");
    try {
      if (navigator.clipboard) await navigator.clipboard.writeText(text);
      else if (!copyFromSelection(text)) {
        setStatus("error");
        return;
      }
      setStatus("copied");
    } catch {
      setStatus("error");
    }
  }

  return (
    <span className="copy-control">
      <button
        type="button"
        className="copy-button"
        onClick={copy}
        aria-label={`複製 ${label}`}
        aria-busy={status === "copying"}
        disabled={status === "copying"}
      >
        {status === "copying"
          ? "稍候"
          : status === "copied"
            ? "已複製"
            : "複製"}
      </button>
      <span className="sr-only" role="status" aria-atomic="true">
        {status === "copying"
          ? `正在複製 ${label}`
          : status === "copied"
            ? `${label}已複製`
            : ""}
      </span>
      {status === "error" && (
        <span className="copy-error" role="alert">
          無法存取剪貼簿，請選取程式碼後複製。
        </span>
      )}
    </span>
  );
}
