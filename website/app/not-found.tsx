import Link from "next/link";
import { DocsLayout } from "./ui";

export default function NotFound() {
  return (
    <DocsLayout title="找不到頁面" lead="可從首頁或搜尋找到需要的說明。">
      <div className="wrap feature-page">
        <Link className="button primary" href="/">回首頁</Link>
      </div>
    </DocsLayout>
  );
}
