import { defineConfig } from '@vben/vite-config';

export default defineConfig(async () => {
  return {
    application: {},
    vite: {
      server: {
        allowedHosts: true,
        proxy: {
          '/admin-api': {
            changeOrigin: true,
            rewrite: (path) => path.replace(/^\/admin-api/, ''),
            // 测试环境后端接口代理地址（切回远端测试环境时改回此项）
            // target: 'https://example.invalid/admin-api',
            // 本地后端（yudao-server 单体 48080，含 iot 模块）
            target: 'http://127.0.0.1:48080/admin-api',
            ws: true,
          },
        },
      },
    },
  };
});
