import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import "./styles/layers.css";
import "./styles/main.scss";
import { App } from "./App";

createRoot(document.getElementById("root")!).render(
    <StrictMode>
      <App/>
    </StrictMode>
);
