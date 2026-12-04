import { test, expect } from '@playwright/test';

test.beforeEach(async ({ page }) => {
  await page.route('**/actuator/health', (route) => route.fulfill({ json: { status: 'UP' } }));
  await page.route('**/actuator/metrics/**', (route) =>
    route.fulfill({ json: { measurements: [{ statistic: 'value', value: 2 }] } }),
  );
  await page.route('**/api/v1/tasks**', (route) =>
    route.fulfill({ json: { items: [], nextCursor: null } }),
  );
  await page.route('**/api/v1/documents**', (route) =>
    route.fulfill({ json: { items: [], nextCursor: null } }),
  );
  await page.route('**/api/v1/batches**', (route) => route.fulfill({ json: [] }));
  await page.route('**/api/v1/dlq**', (route) =>
    route.fulfill({ json: { items: [], nextCursor: null } }),
  );
});

test('console renders and navigates across all views', async ({ page }) => {
  await page.goto('/');
  await expect(page.locator('.brand-name')).toContainText('续程');

  await page.getByRole('button', { name: '文档库' }).click();
  await expect(page.getByRole('heading', { name: '文档库' })).toBeVisible();

  await page.getByRole('button', { name: '批次' }).click();
  await expect(page.getByRole('heading', { name: '批次' })).toBeVisible();

  await page.getByRole('button', { name: '死信' }).click();
  await expect(page.getByRole('heading', { name: '死信队列（FAILED）' })).toBeVisible();

  await page.getByRole('button', { name: '设置' }).click();
  await expect(page.getByRole('heading', { name: '设置' })).toBeVisible();
});