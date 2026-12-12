// Capturas de tela do Lote 3 da vistoria (spec X, X10 a X13). Só roda com CAPTURAS=<pasta> (as imagens ficam fora do repositório):
//   CAPTURAS=C:/Temp/wtx3-shots npx playwright test roteiro-x-lote3
import { test } from '@playwright/test';
import { entrarComoSessao, simularApi, type Cenario, type TemaDoCliente } from './api';
import { mkdirSync } from 'node:fs';
import { join } from 'node:path';
import { SEG_A_SAB_06_17, simularAgenda } from './agenda-simulada';

const TEMAS: { nome: string; id: TemaDoCliente }[] = [
  { nome: 'claro', id: 'deu-retorno' },
  { nome: 'escuro', id: 'deu-retorno-escuro' },
];
const TAMANHOS = [
  { nome: '1920x889', largura: 1920, altura: 889 },
  { nome: '390x844', largura: 390, altura: 844 },
];
const TELAS: { nome: string; url: string; extras?: Partial<Cenario>; antes?: string; rolar?: string }[] = [
  { nome: 'inicio', url: '/cliente', rolar: '[data-cartao="passadas"]' },
  { nome: 'inicio-pausada', url: '/cliente', extras: { estadoDaIa: 'pausada' }, rolar: '[data-cartao="passadas"]' },
  { nome: 'meu-whatsapp-pausada', url: '/cliente/whatsapp', extras: { estadoDaIa: 'pausada' } },
  { nome: 'meu-whatsapp-acompanhada', url: '/cliente/whatsapp', extras: { estadoDaIa: 'acompanhada' } },
  { nome: 'configurar-pausada', url: '/cliente/configurar', extras: { estadoDaIa: 'pausada' } },
  { nome: 'configurar-acompanhada', url: '/cliente/configurar', extras: { estadoDaIa: 'acompanhada' } },
  { nome: 'indicadores', url: '/cliente/indicadores', rolar: '[data-cartao="avaliacoes"]' },
  { nome: 'agenda', url: '/cliente/agenda' },
  { nome: 'retomada-ligada', url: '/cliente/configurar', extras: { retomada: 'ligada' }, antes: '[data-etapa="retomada"]' },
  { nome: 'retomada-pausada', url: '/cliente/configurar', extras: { retomada: 'pausada' }, antes: '[data-etapa="retomada"]' },
  { nome: 'retomada-desligada', url: '/cliente/configurar', extras: { retomada: 'desligada' }, antes: '[data-etapa="retomada"]' },
];

test.skip(!process.env['CAPTURAS'], 'defina CAPTURAS=<pasta> para gerar as capturas');

for (const tela of TELAS) {
  for (const tema of TEMAS) {
    for (const tamanho of TAMANHOS) {
      test(`${tela.nome} ${tema.nome} ${tamanho.nome}`, async ({ page }) => {
        await page.setViewportSize({ width: tamanho.largura, height: tamanho.altura });
        simularApi(page, { painel: 'cliente', tema: tema.id, mensagens: 45, ...tela.extras });
        if (tela.nome === 'inicio-pausada')
          await page.route('**/api/cliente/inicio**', (rota) =>
            rota.fulfill({
              status: 200,
              contentType: 'application/json',
              body: JSON.stringify({
                periodo: { desde: '2026-10-09', ate: '2026-10-15' },
                atendidas: 48,
                fora_do_horario: 8,
                primeira_resposta_mediana_s: 42,
                esperando_agora: 0,
                sem_resposta_agora: 0,
                passadas_para_a_equipe: 0,
                passadas_em_conversas: 0,
                ia_pausada_no_periodo: true,
                anterior: { existe: true, atendidas: 40, fora_do_horario: 6, primeira_resposta_mediana_s: 55 },
                retomadas: null,
                proximos_passos: null,
              }),
            }),
          );
        if (tela.nome === 'agenda') await simularAgenda(page, { expediente: SEG_A_SAB_06_17, compromissoDaTerca18: true });
        await entrarComoSessao(page);
        await page.goto(`/admin${tela.url}`);
        await page.waitForLoadState('networkidle');
        if (tela.antes) await page.locator(tela.antes).click();
        if (tela.nome === 'agenda') {
          await page.locator('[data-visao="semana"]').click().catch(() => undefined);
          await page.waitForLoadState('networkidle');
        }
        await page.waitForTimeout(600);
        // Página inteira: os cartões do Início ficam abaixo da dobra
        const pasta = process.env['CAPTURAS'] as string;
        mkdirSync(pasta, { recursive: true });
        await page.screenshot({ path: join(pasta, `${tela.nome}-${tema.nome}-${tamanho.nome}.png`), fullPage: true });
        if (tela.rolar) {
          await page.locator(tela.rolar).first().scrollIntoViewIfNeeded();
          await page.waitForTimeout(300);
          await page.screenshot({ path: join(pasta, `${tela.nome}-rolado-${tema.nome}-${tamanho.nome}.png`) });
        }
      });
    }
  }
}
