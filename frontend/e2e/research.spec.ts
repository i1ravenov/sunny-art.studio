import { expect, type Page, test } from '@playwright/test';

async function signInWithNewProject(page: Page) {
  const password = process.env.DEV_USER_PASSWORD;
  if (!password) throw new Error('Set DEV_USER_PASSWORD to the value in .env');
  await page.goto('/login');
  await page.getByLabel(/user/i).fill('alice');
  await page.getByLabel(/password/i).first().fill(password);
  await page.getByRole('button', { name: /sign in|log in/i }).click();
  await page.getByRole('button', { name: /new project/i }).first().click();
  const dialog = page.getByRole('dialog');
  const title = `E2E ${Date.now()}`;
  await dialog.getByLabel(/title/i).fill(title);
  await dialog.getByRole('button', { name: /create/i }).click();
  await expect(page.getByRole('heading', { name: title })).toBeVisible();
}

async function startResearch(page: Page, question: string) {
  await page.getByLabel('Research question').fill(question);
  await page.getByRole('button', { name: 'Start research' }).click();
  await expect(page.getByRole('heading', { name: question })).toBeVisible();
}

test('a research run goes live from start to finish', async ({ page }) => {
  await signInWithNewProject(page);
  await startResearch(page, 'Does the stub finish?');
  await expect(page.getByText('RUNNING', { exact: true })).toBeVisible();
  await expect(page.getByText('COMPLETED', { exact: true })).toBeVisible();
  await expect(page.getByText('Incomplete: no sources were collected.')).toBeVisible();
  await expect(page.getByText('Writing the report')).toBeVisible();

  await page.reload(); // history survives
  await expect(page.getByText('COMPLETED', { exact: true })).toBeVisible();
  await expect(page.getByText('Writing the report')).toBeVisible();
});

test('a running research run can be cancelled', async ({ page }) => {
  await signInWithNewProject(page);
  await startResearch(page, 'Can I cancel this?');
  await expect(page.getByText('RUNNING', { exact: true })).toBeVisible();
  await page.getByRole('button', { name: 'Cancel' }).click();
  await expect(page.getByText('CANCELLED', { exact: true })).toBeVisible();
});
