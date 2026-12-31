import { expect, test } from '@playwright/test'
import { AxeBuilder } from '@axe-core/playwright'

test('demo opens a scoped workspace, supports narrow screens and signs out', async ({ page }) => {
  await page.goto('/audit')
  page.on('pageerror', (err) => {
    throw err
  })
  await expect(page.getByRole('heading', { name: 'Sign in' })).toBeVisible()
  await page.getByRole('button', { name: 'Explore demo' }).click()
  await expect(page.getByRole('heading', { name: 'Overview' })).toBeVisible()
  await expect(page.getByRole('table', { name: 'Latest metric samples' })).toBeVisible()
  await page.getByRole('button', { name: /Memory/ }).click()
  await expect(page.getByRole('heading', { name: 'Memory' })).toBeVisible()
  await expect(page.locator('canvas').first()).toBeVisible()
  const results = await new AxeBuilder({ page }).withTags(['wcag2a', 'wcag2aa', 'wcag21aa']).analyze()
  expect(results.violations.map((v) => [v.id, v.nodes.map((node) => node.target)])).toEqual([])
  await page.getByRole('button', { name: 'Use dark theme' }).click()
  await expect(page.locator('html')).toHaveClass(/dark/)
  await page.getByRole('button', { name: 'Use light theme' }).click()
  await expect(page.locator('html')).not.toHaveClass(/dark/)
  await page.keyboard.press('Control+k')
  await page.getByRole('searchbox', { name: 'Find a page' }).fill('Telemetry')
  await page.keyboard.press('Enter')
  await expect(page.getByRole('heading', { name: 'Collection quality' })).toBeVisible()
  await page.getByRole('link', { name: 'Overview', exact: true }).click()
  await expect(page.getByRole('table', { name: 'Latest metric samples' })).toBeVisible()
  await page.setViewportSize({ width: 390, height: 844 })
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390)
  await page.getByRole('button', { name: 'Toggle navigation' }).click()
  await page.getByRole('link', { name: 'Infrastructure', exact: true }).click()
  await expect(page.getByRole('table', { name: 'Workloads' })).toBeVisible()
  await page.getByRole('button', { name: 'Toggle navigation' }).click()
  await page.getByRole('button', { name: 'Sign out' }).click()
  await expect(page.getByRole('heading', { name: 'Sign in' })).toBeVisible()
})

test('demo forecast, guarded recommendation, audit trail and simulation', async ({ page }) => {
  await page.goto('/')
  await page.getByRole('button', { name: 'Explore demo' }).click()
  await expect(page.getByRole('heading', { name: 'Overview' })).toBeVisible()
  const open = async (label: string) => page.getByRole('link', { name: label, exact: true }).click()

  await open('Predictions')
  await page.getByRole('button', { name: 'Run forecast' }).click()
  await expect(page.getByText('Upper · P90')).toBeVisible()

  await open('Scaling')
  await page.getByRole('button', { name: 'Evaluate policy' }).click()
  const recommendation = page.getByRole('article').first()
  await expect(recommendation).toBeVisible()
  if (await recommendation.getByText('PENDING').isVisible()) {
    await recommendation.getByRole('button', { name: 'Approve' }).click()
    await recommendation.getByRole('button', { name: /Confirm scaling/ }).click()
    await expect(recommendation.getByText('SIMULATED')).toBeVisible()
  } else {
    await expect(recommendation.getByText('OBSERVED')).toBeVisible()
    await expect(recommendation.getByRole('button', { name: 'Approve' })).toHaveCount(0)
  }
  await page.getByRole('button', { name: 'Freeze scaling' }).click()
  await expect(page.getByRole('heading', { name: 'Scaling frozen' })).toBeVisible()
  await open('Audit log')
  await expect(page.getByRole('cell', { name: 'evaluate', exact: true })).toBeVisible()
  await expect(page.getByRole('cell', { name: 'freeze', exact: true })).toBeVisible()

  await open('Simulation')
  await page.getByRole('button', { name: 'Run simulation' }).click()
  await expect(page.getByRole('cell', { name: 'PREDICTIVE' })).toBeVisible()
  const download = page.waitForEvent('download')
  await page.getByRole('link', { name: 'Download CSV' }).click()
  expect(await (await download).failure()).toBeNull()
})
