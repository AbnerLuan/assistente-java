// Capturas de tela do Lote 2 da vistoria (spec X, X5 a X9): o primeiro acesso do cliente. Só roda com CAPTURAS=<pasta> (as imagens ficam fora do repositório):
//   CAPTURAS=C:/Temp/wtx2-shots/antes npx playwright test roteiro-x-lote2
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
const TELAS: { nome: string; painel: 'cliente' | 'equipe' | 'aberto'; url: string; extras?: Partial<Cenario> }[] = [
  { nome: 'inicio-sem-whatsapp', painel: 'cliente', url: '/cliente', extras: { ativacao: 'sem-whatsapp' } },
  { nome: 'inicio-andamento', painel: 'cliente', url: '/cliente', extras: { ativacao: 'andamento' } },
  { nome: 'inicio-acompanhada', painel: 'cliente', url: '/cliente', extras: { ativacao: 'acompanhada' } },
  { nome: 'configurar-sem-whatsapp', painel: 'cliente', url: '/cliente/configurar', extras: { ativacao: 'sem-whatsapp' } },
  { nome: 'conversas-sem-whatsapp', painel: 'cliente', url: '/cliente/conversas', extras: { ativacao: 'sem-whatsapp' } },
  { nome: 'indicadores-sem-whatsapp', painel: 'cliente', url: '/cliente/indicadores', extras: { ativacao: 'sem-whatsapp' } },
  { nome: 'whatsapp-sem-whatsapp', painel: 'cliente', url: '/cliente/whatsapp', extras: { ativacao: 'sem-whatsapp' } },
  { nome: 'plano-teste-sem-asaas', painel: 'cliente', url: '/cliente/plano', extras: { cobranca: 'teste-sem-asaas' } },
  { nome: 'plano-teste-com-asaas', painel: 'cliente', url: '/cliente/plano', extras: { cobranca: 'teste-com-asaas' } },
  { nome: 'plano-ver-como', painel: 'cliente', url: '/cliente/plano', extras: { cobranca: 'teste-sem-asaas', verComo: true, responsavel: false } },
  { nome: 'conta-responsavel', painel: 'cliente', url: '/cliente/conta' },
  { nome: 'conta-ver-como', painel: 'cliente', url: '/cliente/conta', extras: { verComo: true, responsavel: false } },
  { nome: 'conta-outra-pessoa', painel: 'cliente', url: '/cliente/conta', extras: { responsavel: false } },
  { nome: 'equipe-ficha-do-cliente', painel: 'equipe', url: '/equipe/clientes/1' },
  { nome: 'cadastro', painel: 'aberto', url: '/cadastro' },
];

test.skip(!process.env['CAPTURAS'], 'defina CAPTURAS=<pasta> para gerar as capturas');

for (const tela of TELAS) {
  for (const tema of TEMAS) {
    for (const tamanho of TAMANHOS) {
      test(`${tela.nome} ${tema.nome} ${tamanho.nome}`, async ({ page }) => {
        await page.setViewportSize({ width: tamanho.largura, height: tamanho.altura });
        simularApi(page, { painel: tela.painel === 'equipe' ? 'equipe' : 'cliente', tema: tema.id, mensagens: 45, ...tela.extras });
        if (tela.painel !== 'aberto') await entrarComoSessao(page, tela.painel === 'equipe' ? tema.id : undefined);
        await page.goto(`/admin${tela.url}`);
        await page.waitForLoadState('networkidle');
        await page.waitForTimeout(600);
        await capturar(page, `${tela.nome}-${tema.nome}-${tamanho.nome}`);
      });
    }
  }
}
