"use client";

import { useEffect, useRef, useState } from "react";
import { errorMessage } from "./api";

/** Charge des donnees au montage et quand `deps` changent ; reload() recharge a la main. */
export function useLoad<T>(loader: () => Promise<T>, deps: unknown[]) {
  const [data, setData] = useState<T | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [tick, setTick] = useState(0);
  const loaderRef = useRef(loader);
  const key = JSON.stringify(deps);

  useEffect(() => {
    loaderRef.current = loader;
  });

  useEffect(() => {
    const reload = () => setTick((t) => t + 1);
    window.addEventListener("data-changed", reload);
    return () => window.removeEventListener("data-changed", reload);
  }, []);

  useEffect(() => {
    let cancelled = false;
    loaderRef
      .current()
      .then((d) => {
        if (!cancelled) {
          setData(d);
          setError(null);
        }
      })
      .catch((e) => !cancelled && setError(errorMessage(e)))
      .finally(() => !cancelled && setLoading(false));
    return () => {
      cancelled = true;
    };
  }, [key, tick]);

  return { data, error, loading, reload: () => setTick((t) => t + 1) };
}
