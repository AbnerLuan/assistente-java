// Roteiro das capturas de tela de antes e depois da correção (spec vistoria X1/X2). Só roda com CAPTURAS=<pasta> (as imagens ficam fora do repositório):
//   CAPTURAS=C:/Temp/wtx12-shots/antes npx playwright test roteiro-de-capturas
import { test } from '@playwright/test';
import { entrarComoSessao, simularApi, type Cenario, type TemaDoCliente } from './api';
import { capturar } from './capturas';

const TEMAS: { nome: string; id: TemaDoCliente }[] = [
  { nome: 'claro', id: 'deu-retorno' },
  { nome: 'escuro', id: 'deu-retorno-escuro' },
  { nome: 'verde', id: 'otimiza' },
];
const TAMANHOS = [
  { nome: '1920x889', largura: 1920, altura: 889 },
  { nome: '390x844', largura: 390, altura: 844 },
];
const TELAS: { nome: string; painel: 'cliente' | 'equipe'; url: string; extras?: Partial<Cenario> }[] = [
  { nome: 'cliente-conversa', painel: 'cliente', url: '/cliente/conversas/1' },
  { nome: 'equipe-atendimento-conversa', painel: 'equipe', url: '/atendimento/1' },
  { nome: 'equipe-conversa-na-ficha', painel: 'equipe', url: '/equipe/clientes/1/conversas/1', extras: { verComo: true } },
  { nome: 'cliente-indicadores', painel: 'cliente', url: '/cliente/indicadores' },
  { nome: 'equipe-indicadores', painel: 'equipe', url: '/atendimento/indicadores' },
  { nome: 'equipe-clientes', painel: 'equipe', url: '/equipe/clientes' },
  {
    nome: 'cliente-menu-ver-como',
    painel: 'cliente',
    url: '/cliente',
    extras: { verComo: true, menu: ['inicio', 'indicadores', 'conversas', 'esperando', 'configurar', 'whatsapp', 'relatorios', 'equipe', 'plano', 'ajuda', 'conta'] },
  },
];

test.skip(!process.env['CAPTURAS'], 'defina CAPTURAS=<pasta> para gerar as capturas');

for (const tela of TELAS) {
  for (const tema of TEMAS) {
    for (const tamanho of TAMANHOS) {
      test(`${tela.nome} ${tema.nome} ${tamanho.nome}`, async ({ page }) => {
        await page.setViewportSize({ width: tamanho.largura, height: tamanho.altura });
        simularApi(page, { painel: tela.painel, tema: tema.id, mensagens: 45, ...tela.extras });
        await entrarComoSessao(page, tela.painel === 'equipe' ? tema.id : undefined);
        await page.goto(`/admin${tela.url}`);
        await page.waitForLoadState('networkidle');
        await page.waitForTimeout(600);
        await capturar(page, `${tela.nome}-${tema.nome}-${tamanho.nome}`);
      });
    }
  }
}
