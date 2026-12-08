import React from "react";
import ReactDOM from "react-dom/client";
import "./styles.css";
import { PopoverApp } from "./components/PopoverApp";
import { WidgetView } from "./components/WidgetView";

const params = new URLSearchParams(window.location.search);
const view = params.get("view") ?? "popover";

const Root: React.FC = () => {
  if (view === "widget-tasks") return <WidgetView taskType="ONE_TIME" />;
  if (view === "widget-routines") return <WidgetView taskType="DAILY_ROUTINE" />;
  return <PopoverApp />;
};

ReactDOM.createRoot(document.getElementById("root")!).render(
  <React.StrictMode>
    <Root />
  </React.StrictMode>
);
