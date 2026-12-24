import React from "react";
import ReactDOM from "react-dom/client";
import { registerSW } from "virtual:pwa-register";
import App from "./App";
import { keepLinkThroughUpdate } from "./linkParams";
import "./styles.css";
import "./discover/discover.css";
import "./podcast/podcast.css";
import "./timetable/timetable.css";
import "./posters/posters.css";
import "./genre/genre.css";

keepLinkThroughUpdate();
registerSW({ immediate: true });

ReactDOM.createRoot(document.getElementById("root")!).render(
  <React.StrictMode>
    <App />
  </React.StrictMode>,
);
