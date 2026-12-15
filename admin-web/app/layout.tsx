import type { Metadata } from "next";
import "./globals.css";

export const metadata: Metadata = {
  title: "Notes Admin - Quản trị hệ thống",
  description: "Trang quản trị ứng dụng quản lý ghi chú học tập cá nhân",
};

export default function RootLayout({
  children,
}: Readonly<{
  children: React.ReactNode;
}>) {
  return (
    <html lang="vi">
      <body className="antialiased">{children}</body>
    </html>
  );
}
