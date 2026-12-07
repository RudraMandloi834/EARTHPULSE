import type { Metadata } from "next";
import "@/styles/globals.css";

export const metadata: Metadata = {
  title: "EARTHPULSE — Global Intelligence Platform",
  description: "Globe-first premium global intelligence and Earth exploration platform.",
};

export default function RootLayout({
  children,
}: {
  children: React.ReactNode;
}) {
  return (
    <html lang="en" className="dark">
      <body className="min-h-screen bg-[#050711] font-sans antialiased text-[#F4F7FF] selection:bg-[#8B5CF6]/35 selection:text-[#F4F7FF]">
        {children}
      </body>
    </html>
  );
}
