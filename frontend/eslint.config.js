import js from "@eslint/js";
import { defineConfig, globalIgnores } from "eslint/config";
import jsxA11y from "eslint-plugin-jsx-a11y";
import react from "eslint-plugin-react";
import hooks from "eslint-plugin-react-hooks";
import refresh from "eslint-plugin-react-refresh";
import unicorn from "eslint-plugin-unicorn";
import globals from "globals";
import tseslint from "typescript-eslint";

export default defineConfig(
    globalIgnores(["dist/", "coverage/"]),
    js.configs.recommended,
    unicorn.configs.unopinionated,
    {
      files: ["*.config.{js,ts}"],
      languageOptions: { globals: globals.node }
    },
    {
      files: ["**/*.{ts,tsx}"],
      extends: [tseslint.configs.recommendedTypeChecked],
      languageOptions: {
        parserOptions: { projectService: true, tsconfigRootDir: import.meta.dirname }
      }
    },
    {
      files: ["src/**/*.{ts,tsx}"],
      extends: [
        react.configs.flat.recommended,
        react.configs.flat["jsx-runtime"],
        hooks.configs.flat.recommended,
        refresh.configs.vite,
        jsxA11y.flatConfigs.recommended
      ],
      languageOptions: { globals: globals.browser },
      settings: { react: { version: "detect" } }
    }
);
