// Ajuda do cliente (spec AJ, CAAJ.3): o arquivo publicado mostra os quatro cartões, cada um com o botão do vídeo. Navegador real, API simulada (nenhuma rede).
import { expect, test } from '@playwright/test';
import { entrarComoSessao, simularApi } from './api';
import { capturar } from './capturas';

for (const largura of [1366, 390]) {
  test(`a Ajuda tem quatro vídeos (${largura}px)`, async ({ page }) => {
    await page.setViewportSize({ width: largura, height: 1000 });
    simularApi(page, { painel: 'cliente', tema: 'deu-retorno' });
    await entrarComoSessao(page, 'deu-retorno');
    await page.goto('/admin/cliente/ajuda');
    await expect(page.locator('[data-topico]')).toHaveCount(4);
    await expect(page.locator('[data-topico] [data-video]')).toHaveCount(4);
    await expect(page.getByRole('heading', { name: 'Ler o Início, Indicadores e Relatórios' })).toBeVisible();
    await capturar(page, `ajuda-${largura}`);
  });
}
