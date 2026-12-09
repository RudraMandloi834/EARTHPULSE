import type { Metadata, Viewport } from "next";
import "@/styles/globals.css";

export const metadata: Metadata = {
  title: "EARTHPULSE — Global Intelligence Platform",
  description: "Globe-first premium global intelligence and Earth exploration platform.",
};

export const viewport: Viewport = {
  width: "device-width",
  initialScale: 1,
  viewportFit: "cover",
};

export default function RootLayout({
  children,
}: {
  children: React.ReactNode;
}) {
  return (
    <html lang="en" className="dark overflow-x-hidden">
      <body className="min-h-screen overflow-x-hidden bg-[#050711] font-sans antialiased text-[#F4F7FF] selection:bg-[#8B5CF6]/35 selection:text-[#F4F7FF]">
        {children}
      </body>
    </html>
  );
}
