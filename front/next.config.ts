import type { NextConfig } from 'next';
import createNextIntlPlugin from 'next-intl/plugin';

const withNextIntl = createNextIntlPlugin('./src/i18n/request.ts');

const apiOrigin = (process.env.API_ORIGIN ?? 'http://localhost:8081').replace(/\/$/, '');

const nextConfig: NextConfig = {
  output: 'standalone',
  images: {
    qualities: [75, 95],
  },
  async rewrites() {
    return [
      {
        source: '/api/v1/:path*',
        destination: `${apiOrigin}/api/v1/:path*`,
      },
    ];
  },
};

export default withNextIntl(nextConfig);
