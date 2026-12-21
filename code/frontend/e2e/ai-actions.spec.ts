import { expect, test } from '@playwright/test'
import { signIn, signOut, unique } from './helpers'

// Needs the AI profile (Knowledge + AI Intelligence; the fake model is enough) and a help article about credits.
test('the AI suggests an article while typing, proposes a credit, the agent asks, a supervisor approves', async ({ page }) => {
  const subject = `Outage ${unique()}`

  await signIn(page, 'supervisor') // the policy the AI must cite
  await page.getByRole('link', { name: 'Knowledge' }).click()
  await page.getByRole('button', { name: 'New article' }).click()
  await page.getByLabel('Title', { exact: true }).fill(`Service credits ${unique()}`)
  await page.getByLabel('Article', { exact: true }).fill('# Outages\nWhen the service is down for more than 4 hours, customers receive a 15% service credit (refund) on that month\'s invoice.')
  await page.getByRole('button', { name: 'Save' }).click()
  await signOut(page)

  await signIn(page, 'customer')
  await page.getByLabel('Subject').fill(subject)
  await page.getByLabel("What's going on?").fill('The service was down for 6 hours yesterday. I want a refund or a credit.')
  await expect(page.getByText('These articles might already answer it')).toBeVisible({ timeout: 30_000 }) // AI-5
  await page.getByRole('button', { name: 'Submit ticket' }).click()
  await expect(page.getByRole('heading', { level: 1, name: subject })).toBeVisible()
  await signOut(page)

  await signIn(page, 'agent')
  await page.getByRole('link', { name: subject }).click()
  await expect(page.getByText('AI summary')).toBeVisible({ timeout: 60_000 }) // AI-4: after the model answers
  const credit = page.getByRole('group', { name: /\d+% service credit/ }) // the model may propose more than this
  await credit.getByRole('button', { name: 'Ask for approval' }).click()
  await expect(credit.getByText('Waiting for a supervisor')).toBeVisible()
  await signOut(page)

  await signIn(page, 'supervisor')
  await page.getByRole('link', { name: 'Approvals' }).click()
  const request = page.locator('div.rounded-2xl', { hasText: subject }).filter({ hasText: 'service credit' })
  await request.getByLabel('Note').fill('Confirmed outage')
  await request.getByRole('button', { name: 'Approve' }).click()
  await expect(page.getByText(new RegExp(`approved · \\d+% service credit on #\\d+ ${subject}`))).toBeVisible()
})
