import { type ReactNode, useCallback, useMemo } from "react";
import { IntlMessageFormat } from "intl-messageformat";
import type { LocaleBundle } from "../types";
import { I18nContext } from "./useI18n";

export function I18nProvider({ bundle, children }: { bundle: LocaleBundle; children: ReactNode }) {
  const localeCode = bundle.meta.code;
  const messages = bundle.messages;

  const t = useCallback(
      (key: string, values?: Record<string, string | number>) => {
        const pattern = messages[key];
        if (!pattern) {
          return key;
        }
        if (!values || Object.keys(values).length === 0) {
          return pattern;
        }
        try {
          const formatted = new IntlMessageFormat(pattern, localeCode).format(values);
          return typeof formatted === "string" ? formatted : Array.isArray(formatted) ? formatted.join("") : String(formatted);
        } catch {
          return pattern;
        }
      },
      [localeCode, messages]
  );

  const value = useMemo(() => ({ localeCode, t }), [localeCode, t]);
  return <I18nContext.Provider value={value}>{children}</I18nContext.Provider>;
}
