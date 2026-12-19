import { createContext, useCallback, useContext, useMemo, type ReactNode } from "react";
import { IntlMessageFormat } from "intl-messageformat";
import type { LocaleBundle } from "../types";

interface I18nContextValue {
  localeCode: string;
  t: (key: string, values?: Record<string, string | number>) => string;
}

const I18nContext = createContext<I18nContextValue>({
  localeCode: "en",
  t: (key) => key
});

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

export function useI18n() {
  return useContext(I18nContext);
}
