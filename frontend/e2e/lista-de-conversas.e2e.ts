// Lista de Conversas do cliente: a etiqueta da situação ("Com a equipe", "IA pausada neste número") nunca fica por cima da hora nem sai da linha. A coluna do número só existe para
// quem tem mais de um número; sem ela, o trecho da mensagem tomava a coluna errada e empurrava a etiqueta. Navegador real, API simulada (nenhuma rede).
import { expect, test, type Page } from '@playwright/test';
import { entrarComoSessao, simularApi } from './api';
import { capturar } from './capturas';

const LONGA = 'Para que possamos dar andamento da forma correta, vamos direcionar seu atendimento ao setor responsável. Por gentileza, aguarde um instante que já retornamos. '.repeat(2);

function conversa(id: number, estado: 'ia' | 'humano', mensagem: string, iaDesligada = false) {
  const em = '2026-12-15T15:45:00Z';
  return {
    conversa_id: id, numero_id: 1, numero_apelido: 'Recepção', jid: `55119999000${id}@s.whatsapp.net`, nome: `Contato Exemplo ${id}`, estado,
    ultimo_cliente_em: em, ultimo_humano_em: em, ultima_mensagem_em: em, aguardando_humano_desde: null, bloqueado: false, ia_desligada: iaDesligada,
    ultima_mensagem: mensagem, nao_lida: id === 2,
  };
}
const CONVERSAS = [conversa(1, 'humano', LONGA), conversa(2, 'ia', LONGA), conversa(3, 'humano', 'ta bom, obrigado'), conversa(4, 'ia', 'Ainda busca opção?'), conversa(5, 'humano', LONGA, true)];

async function abrir(page: Page, largura: number, numeros: 1 | 2): Promise<void> {
  await page.setViewportSize({ width: largura, height: 889 });
  simularApi(page, { painel: 'cliente', tema: 'deu-retorno-escuro', estadoDaIa: 'pausada' });
  // A rota registrada por último vale primeiro
  await page.route('**/api/atendimento/conversas?*', (r) => r.fulfill({ json: CONVERSAS }));
  await page.route('**/api/atendimento/conversas', (r) => r.fulfill({ json: CONVERSAS }));
  await page.route('**/api/numeros', (r) =>
    r.fulfill({ json: [1, 2].slice(0, numeros).map((id) => ({ id, apelido: `Número ${id}`, status: 'conectado', conexao: 'conectado', motivo: null, ativo: true })) }));
  await entrarComoSessao(page);
  await page.goto('/admin/cliente/conversas');
  await expect(page.locator('[data-conversa]')).toHaveCount(CONVERSAS.length);
  await expect(page.locator('[data-situacao]', { hasText: 'IA pausada neste número' })).toHaveCount(2);
  await expect(page.locator('[data-situacao]', { hasText: 'Com a equipe' })).toHaveCount(3);
  await expect(page.locator('[data-numero]')).toHaveCount(numeros === 2 ? CONVERSAS.length : 0);
}

for (const numeros of [1, 2] as const) {
  for (const largura of [1920, 1366, 1200, 1024, 768, 390]) {
    test(`etiqueta, trecho e hora não se sobrepõem (${numeros} número(s), ${largura}px)`, async ({ page }) => {
      await abrir(page, largura, numeros);
      await capturar(page, `lista-de-conversas-${numeros}n-${largura}`);
      const linhas = await page.locator('[data-conversa]').evaluateAll((ls) =>
        ls.map((l) => {
          const caixa = (e: Element) => {
            const r = e.getBoundingClientRect();
            return { nome: e.className || e.tagName, e: r.left, d: r.right, t: r.top, b: r.bottom };
          };
          return {
            linha: caixa(l),
            // O texto das etiquetas pode vazar da caixa que as agrupa: mede cada etiqueta
            partes: [...l.querySelectorAll('.conversas-linha__nome, .conversas-linha__numero, .conversas-linha__previa, .otz-tag, time')].map(caixa),
          };
        }),
      );
      const problemas: string[] = [];
      linhas.forEach(({ linha, partes }, i) => {
        partes.forEach((a, j) => {
          if (a.e < linha.e - 1 || a.d > linha.d + 1) problemas.push(`linha ${i + 1}: ${a.nome} sai da linha`);
          for (const b of partes.slice(j + 1))
            if (a.e < b.d - 1 && b.e < a.d - 1 && a.t < b.b - 1 && b.t < a.b - 1) problemas.push(`linha ${i + 1}: ${a.nome} sobre ${b.nome}`);
        });
        const previa = partes.find((p) => p.nome.includes('previa'))!;
        if (previa.d - previa.e < 80) problemas.push(`linha ${i + 1}: trecho com ${Math.round(previa.d - previa.e)}px`);
      });
      // A hora fica alinhada à direita em todas as linhas
      const direitas = linhas.map(({ partes }) => partes.find((p) => p.nome.includes('hora'))!.d);
      expect(Math.max(...direitas) - Math.min(...direitas)).toBeLessThanOrEqual(1);
      expect(problemas).toEqual([]);
    });
  }
}
