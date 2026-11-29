// Spec U5 (CAU5.1 e CAU5.2, a parte que o jsdom enxerga): a compactação da conversa do atendimento está no CSS e no template. As alturas (400 px a 1920×889,
// 300 px a 1366×768) são medidas num navegador de verdade; aqui ficam as regras que as sustentam e a garantia de que nada saiu da tela.
import { lerArquivo } from '../test/spec40';

describe('CAU5.1 CSS da conversa compacta', () => {
  it('o cabeçalho junta telefone e "Atualizado às" numa linha e o nome usa o título de seção', async () => {
    const css = await lerArquivo('src/app/atendimento/atendimento-conversa-compacta.css');
    expect(css).toMatch(/\.atendimento-conversa__titulos \{[^}]*display:\s*flex[^}]*flex-wrap:\s*wrap/);
    expect(css).toMatch(/\.atendimento-conversa__nome \{[^}]*typography-section-title/);
    expect(css).toMatch(/\.atendimento-conversa__atualizacao \{[^}]*display:\s*inline-block/);
  });

  it('o formulário é enxuto: textarea baixa que cresce, rótulo e aviso na mesma linha', async () => {
    const css = await lerArquivo('src/app/atendimento/atendimento-conversa-compacta.css');
    expect(css).toMatch(/\.atendimento-conversa__envio-texto \{[^}]*min-height:\s*2\.75rem[^}]*field-sizing:\s*content/);
    expect(css).toMatch(/\.atendimento-conversa__envio > \.otz-campo \{[^}]*display:\s*grid/);
  });

  it('com a conversa aberta a reserva da Iza é devolvida e a sobreposição segue impossível (sem sticky nem 100vh)', async () => {
    const lista = await lerArquivo('src/app/atendimento/atendimento-lista-conversa.css');
    expect(lista).toMatch(/atendimento-lista__host--com-detalhe\) \{ margin-bottom: calc\(var\(--otz-space-lg\) - var\(--otz-iza-reserve\)\)/);
    const abas = await lerArquivo('src/app/atendimento/atendimento-conversa-compacta.css');
    for (const texto of [lista, abas]) {
      expect(texto).not.toMatch(/position:\s*sticky/);
      expect(texto).not.toMatch(/100vh/);
    }
  });
});

describe('CAU5.2 nada de informação ou ação removida', () => {
  it('o título "Histórico" continua no DOM, só escondido do olho (otz-sr-only), ligado ao aria-labelledby', async () => {
    const ts = await lerArquivo('src/app/atendimento/atendimento-conversa.page.ts');
    expect(ts).toMatch(/<div class="otz-sr-only">\s*<h3 class="otz-secao__titulo" id="atendimento-conversa-historico">Histórico<\/h3>/);
    expect(ts).toContain('aria-labelledby="atendimento-conversa-historico"');
  });

  it('"Atualizado às" fica dentro do bloco de títulos, com o formulário, o contador e a ajuda intactos', async () => {
    const ts = await lerArquivo('src/app/atendimento/atendimento-conversa.page.ts');
    expect(ts).toMatch(/atendimento-conversa__titulos[\s\S]*<app-atualizacao class="atendimento-conversa__atualizacao"[\s\S]*otz-cabecalho-pagina__acoes/);
    for (const trecho of ['data-detalhes', 'data-voltar-lista', 'atendimento-envio-contador', 'atendimento.envio.apoio', 'data-envio-aviso-ia']) {
      expect(ts).toContain(trecho);
    }
  });
});
