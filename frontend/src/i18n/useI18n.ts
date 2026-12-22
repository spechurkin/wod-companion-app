import { createContext, useContext } from "react";

interface I18nContextValue {
  localeCode: string;
  t: (key: string, values?: Record<string, string | number>) => string;
}

export const I18nContext = createContext<I18nContextValue>({
  localeCode: "en",
  t: (key) => key
});

export function useI18n() {
  return useContext(I18nContext);
}
