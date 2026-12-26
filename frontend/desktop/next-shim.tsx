/** Remplace next/link et next/navigation dans l'application de bureau (voir vite.config.mts) : une page, sans Next.js. */
import { useSyncExternalStore, type ComponentProps } from "react";

const subscribe = (changed: () => void) => {
  window.addEventListener("popstate", changed);
  return () => window.removeEventListener("popstate", changed);
};

function push(href: string) {
  history.pushState(null, "", href);
  window.dispatchEvent(new PopStateEvent("popstate"));
  window.scrollTo(0, 0);
}
const router = { push };

export const usePathname = () => useSyncExternalStore(subscribe, () => location.pathname);
export const useRouter = () => router;
/** Seule adresse avec un parametre : /devis/{id}. */
export const useParams = <T,>() => ({ id: usePathname().split("/")[2] }) as T;

export default function Link({ href, onClick, ...props }: ComponentProps<"a"> & { href: string }) {
  return (
    <a
      {...props}
      href={href}
      onClick={(e) => {
        onClick?.(e);
        e.preventDefault();
        push(href);
      }}
    />
  );
}
