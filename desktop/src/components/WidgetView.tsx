import React, { useEffect, useState } from "react";
import { invoke } from "@tauri-apps/api/core";
import { listen } from "@tauri-apps/api/event";
import { IconCheck, IconLayers, IconLock, IconUnlock } from "./icons/KokinaIcons";
import {
  type DesktopLocalState,
  type TaskType,
  type WidgetLayerMode,
  todayDateKey,
} from "../types";

interface WidgetViewProps {
  taskType: TaskType;
}

export const WidgetView: React.FC<WidgetViewProps> = ({ taskType }) => {
  const [state, setState] = useState<DesktopLocalState | null>(null);
  const label = taskType === "ONE_TIME" ? "widget-tasks" : "widget-routines";
  const isTasks = taskType === "ONE_TIME";

  useEffect(() => {
    invoke<DesktopLocalState>("get_state").then(setState).catch(() => {});
    const unlisten = listen<DesktopLocalState>("kokina-state-updated", (e) => {
      setState(e.payload);
    });
    return () => {
      unlisten.then((fn) => fn());
    };
  }, []);

  const theme = state?.payload.preferences.themeMode ?? "DARK";
  const widgetCfg = isTasks ? state?.widgetTasks : state?.widgetRoutines;
  const locked = widgetCfg?.locked ?? false;
  const layerMode: WidgetLayerMode = widgetCfg?.layerMode ?? "DESKTOP_PINNED";
  const isOffDay = state?.payload.preferences.isOffDayMode ?? false;
  const today = todayDateKey();

  const tasks = (state?.payload.tasks ?? []).filter(
    (t) => !t.isArchived && t.type === taskType && (!isOffDay || t.isOffDayTask)
  );
  const completedToday = new Set(
    (state?.payload.taskLogs ?? [])
      .filter((l) => l.dateKey === today && l.status === "COMPLETED")
      .map((l) => l.taskId)
  );

  const accentColor = isTasks ? "var(--tasks-fill)" : "var(--routines-fill)";
  const accentEdge = isTasks ? "var(--tasks-edge)" : "var(--routines-edge)";

  const toggleLock = () => {
    invoke("set_widget_options", { label, locked: !locked }).catch(() => {});
  };

  const toggleLayer = () => {
    const next: WidgetLayerMode =
      layerMode === "DESKTOP_PINNED" ? "ALWAYS_ON_TOP" : "DESKTOP_PINNED";
    invoke("set_widget_options", { label, layerMode: next }).catch(() => {});
  };

  const handleToggleTask = (taskId: number) => {
    invoke<DesktopLocalState>("toggle_widget_task", { taskId })
      .then(setState)
      .catch(() => {});
  };

  const openPopover = () => {
    invoke("open_popover_from_widget").catch(() => {});
  };

  return (
    <div data-theme={theme} className="window-frame">
      <div
        className="widget-shell"
        style={{
          borderColor: accentEdge,
          boxShadow: `0 3.5px 0 0 ${accentEdge}`,
        }}
      >
      <div
        data-tauri-drag-region={!locked ? true : undefined}
        style={{
          display: "flex",
          alignItems: "center",
          justifyContent: "space-between",
          paddingBottom: 8,
          marginBottom: 8,
          borderBottom: "1.5px solid var(--card-border)",
          cursor: locked ? "default" : "grab",
        }}
      >
        <div
          onClick={openPopover}
          style={{
            fontWeight: 800,
            fontSize: 14,
            color: accentColor,
            cursor: "pointer",
          }}
        >
          {isTasks ? "Kokina • Görevler" : "Kokina • Rutinler"}
        </div>

        <div style={{ display: "flex", gap: 4 }}>
          <button
            className="icon-btn"
            style={{
              width: 24,
              height: 24,
              borderColor: locked ? "var(--amber-edge)" : undefined,
            }}
            title={locked ? "Konum Kilitli (Aç)" : "Konumu Kilitle"}
            onClick={toggleLock}
          >
            {locked ? <IconLock size={14} accentColor="var(--amber-fill)" /> : <IconUnlock size={14} />}
          </button>
          <button
            className="icon-btn"
            style={{
              width: 24,
              height: 24,
              borderColor: layerMode === "ALWAYS_ON_TOP" ? accentEdge : undefined,
            }}
            title={
              layerMode === "DESKTOP_PINNED"
                ? "Masaüstüne Sabit (Üste Al)"
                : "Her Zaman Üstte (Masaüstüne Sabitle)"
            }
            onClick={toggleLayer}
          >
            <IconLayers
              size={14}
              topAccentColor={layerMode === "ALWAYS_ON_TOP" ? accentColor : undefined}
            />
          </button>
        </div>
      </div>

      <div style={{ flex: 1, overflowY: "auto", display: "flex", flexDirection: "column", gap: 6 }}>
        {tasks.length === 0 ? (
          <div style={{ fontSize: 12, color: "var(--on-muted)", textAlign: "center", marginTop: 24 }}>
            {isOffDay ? "Off-Day için işaretli adım yok." : "Bugün sakin bir liste."}
          </div>
        ) : (
          tasks.map((task) => {
            const done = completedToday.has(task.id);
            return (
              <div
                key={task.id}
                style={{
                  display: "flex",
                  alignItems: "center",
                  gap: 8,
                  padding: "7px 8px",
                  borderRadius: 10,
                  background: "var(--surface-var)",
                  border: "1.5px solid var(--card-border)",
                  opacity: done ? 0.58 : 1,
                }}
              >
                <button
                  onClick={() => handleToggleTask(task.id)}
                  style={{
                    width: 20,
                    height: 20,
                    borderRadius: 6,
                    border: `1.5px solid ${done ? accentEdge : "var(--on-muted)"}`,
                    background: done ? accentColor : "transparent",
                    color: done ? (isTasks ? "var(--on-tasks)" : "var(--on-routines)") : "transparent",
                    display: "inline-flex",
                    alignItems: "center",
                    justifyContent: "center",
                    cursor: "pointer",
                    flexShrink: 0,
                  }}
                >
                  {done && (
                    <IconCheck
                      size={12}
                      color={isTasks ? "var(--on-tasks)" : "var(--on-routines)"}
                    />
                  )}
                </button>
                <div
                  onClick={openPopover}
                  style={{
                    flex: 1,
                    fontSize: 12.5,
                    fontWeight: 600,
                    textDecoration: done ? "line-through" : "none",
                    cursor: "pointer",
                    overflow: "hidden",
                    textOverflow: "ellipsis",
                    whiteSpace: "nowrap",
                  }}
                >
                  {task.title}
                </div>
                <span style={{ fontSize: 11, fontWeight: 800, color: accentColor }}>
                  {task.resistanceScore}
                </span>
              </div>
            );
          })
        )}
      </div>
    </div>
    </div>
  );
};
