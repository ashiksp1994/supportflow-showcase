import { expect, test } from '@playwright/test'
import { signIn, signOut, unique } from './helpers'

test('a client rates a resolved ticket; the supervisor sees it on the dashboard, the ticket admin in the audit log', async ({ page }) => {
  const subject = `Rate me ${unique()}`

  await signIn(page, 'customer')
  await page.getByLabel('Subject').fill(subject)
  await page.getByLabel("What's going on?").fill('The scanner shows an error.')
  await page.getByRole('button', { name: 'Submit ticket' }).click()
  await expect(page.getByRole('heading', { level: 1, name: subject })).toBeVisible()
  await signOut(page)

  await signIn(page, 'agent')
  await page.getByRole('link', { name: subject }).click()
  await page.getByLabel('Reply').fill('Restart it and the error is gone.')
  await page.getByRole('button', { name: 'Send reply' }).click()
  await expect(page.getByLabel('Status')).toHaveValue('OPEN')
  await page.getByLabel('Status').selectOption('RESOLVED')
  await expect(page.getByLabel('Status')).toHaveValue('RESOLVED')
  await signOut(page)

  await signIn(page, 'customer')
  await page.getByRole('link', { name: subject }).click()
  await expect(page.getByText('How did we do?')).toBeVisible()
  await page.getByRole('radio', { name: '5 of 5' }).click()
  await page.getByLabel('Comment (optional)').fill('Fast and friendly')
  await page.getByRole('button', { name: 'Send rating' }).click()
  await expect(page.getByText('Thanks for your rating')).toBeVisible()
  await signOut(page)

  await signIn(page, 'supervisor')
  await page.getByRole('link', { name: 'Dashboard' }).click()
  await expect(page.getByRole('heading', { level: 1, name: 'Dashboard' })).toBeVisible()
  await expect(page.getByText('Satisfaction (CSAT)')).toBeVisible()
  await expect(async () => { // the rating reaches the read model through Kafka
    await page.reload()
    await expect(page.getByText(/[1-9]\d* ratings? in 30 days/)).toBeVisible({ timeout: 2_000 })
  }).toPass({ timeout: 20_000 })
  await expect(page.getByText('Workload per agent')).toBeVisible()
  await signOut(page)

  await signIn(page, 'ticket-admin')
  await page.getByRole('link', { name: 'Audit log' }).click()
  await page.getByRole('radio', { name: 'Tickets' }).click()
  await expect(page.getByText('ticket.rated').first()).toBeVisible()
  await expect(page.getByText(/ 5\/5$/).first()).toBeVisible()
})
