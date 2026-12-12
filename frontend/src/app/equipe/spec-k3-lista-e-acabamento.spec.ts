// Spec K3: a lista de clientes da equipe (etiqueta, "Dia X de 30", reais, Atenção, busca e ordenação) e o acabamento do painel (menu, sessão, bolhas, vocabulário). API simulada; dados sintéticos.
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import { ClienteDoSuporte } from '../core/api';
import { lerArquivo } from '../test/spec40';
import { CHAVE_COTACAO } from '../shared/formatos-da-equipe';
import { ClientesPage } from './clientes.page';

function cliente(extra: Partial<ClienteDoSuporte>): ClienteDoSuporte {
  return {
    id: 11,
    nome: 'Clínica Alfa',
    situacao: 'ativo',
    assinatura: 'teste',
    numeros_total: 1,
    numeros_conectados: 1,
    numero_pior_status: null,
    numero_pior_status_em: null,
    ultima_recebida_em: '2026-10-15T13:00:00',
    falhas_24h: 0,
    esperando_agora: 0,
    custo_ia_mes_usd: 2,
    limite_custo_ia_usd: 20,
    custo_ia_percentual: 10,
    inicio_do_teste: '2026-10-12',
    dia_do_teste: 3,
    minutos_de_suporte_mes: 0,
    calculado_em: '2026-10-15T14:29:00',
    atualizado_ha_s: 60,
    erro_em: null,
    atencao: [],
    ...extra,
  };
}

let http: HttpTestingController;
let f: ComponentFixture<ClientesPage>;
const el = () => f.nativeElement as HTMLElement;
const texto = (e: Element | null) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
const nomes = () => Array.from(el().querySelectorAll('[data-tabela] [data-cliente] th')).map((t) => texto(t).replace(/ (Ativo|Pendente|Suspenso|Encerrado)$/, ''));

function abrir(lista: ClienteDoSuporte[]): void {
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [provideRouter([]), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting()],
  });
  http = TestBed.inject(HttpTestingController);
  f = TestBed.createComponent(ClientesPage);
  f.detectChanges();
  http.expectOne('/api/equipe/suporte/clientes').flush(lista);
  f.detectChanges();
}

beforeEach(() => localStorage.clear());
afterEach(() => {
  // Spec U14: a lista pede também a contagem de bases em bloco único; estas specs não a exercitam
  http.match((r) => r.url.endsWith('/bases-em-bloco-unico'));
  http.verify();
  localStorage.clear();
});

describe('CAK3.1 situação como etiqueta colorida', () => {
  it('ativo, pendente e suspenso ganham etiqueta com a cor da situação e o texto dela, ao lado do nome', () => {
    abrir([
      cliente({ id: 11, nome: 'A', situacao: 'ativo' }),
      cliente({ id: 2, nome: 'B', situacao: 'pendente' }),
      cliente({ id: 3, nome: 'C', situacao: 'suspenso' }),
    ]);
    const tags = Array.from(el().querySelectorAll('[data-tabela] [data-situacao]'));
    expect(tags.map((t) => texto(t))).toEqual(['Ativo', 'Pendente', 'Suspenso']);
    expect(tags.map((t) => t.className)).toEqual([
      expect.stringContaining('otz-tag--concluido'),
      expect.stringContaining('otz-tag--andamento'),
      expect.stringContaining('otz-tag--erro'),
    ]);
    expect(tags[0].closest('th')).not.toBeNull();
  });

  it('a etiqueta não usa a variante pequena (12 px) e a página não tem <small> de 11 px', async () => {
    abrir([cliente({})]);
    expect(el().querySelector('[data-situacao].otz-tag--pequena')).toBeNull();
    expect(el().querySelector('small')).toBeNull();
    const ts = await lerArquivo('src/app/equipe/clientes.page.ts');
    expect(ts).toMatch(/\.clientes__etiqueta \{[^}]*typography-dense/);
    expect(ts).not.toMatch(/font-size:\s*(1[01]|[0-9])px/);
  });
});

describe('CAK3.2 "Dia X de 30" com destaque nos últimos cinco dias', () => {
  it('mostra "Dia 3 de 30"; do dia 26 em diante vai em destaque; sem teste (0 ou vazio) é traço', () => {
    abrir([
      cliente({ id: 11, nome: 'A', dia_do_teste: 3 }),
      cliente({ id: 2, nome: 'B', dia_do_teste: 25 }),
      cliente({ id: 3, nome: 'C', dia_do_teste: 26 }),
      cliente({ id: 4, nome: 'D', dia_do_teste: 30 }),
      cliente({ id: 5, nome: 'E', dia_do_teste: 0 }),
      cliente({ id: 6, nome: 'F', dia_do_teste: null }),
    ]);
    const dias = Array.from(el().querySelectorAll('[data-tabela] [data-dia]'));
    expect(dias.map((d) => texto(d))).toEqual(['Dia 3 de 30', 'Dia 25 de 30', 'Dia 26 de 30', 'Dia 30 de 30', '—', '—']);
    expect(dias.map((d) => d.classList.contains('clientes__dia--final'))).toEqual([false, false, true, true, false, false]);
  });
});

describe('CAK3.3 custo de IA em reais', () => {
  it('usa a cotação padrão (R$ 5,50) e, com a cotação da tela Custos, a dela', () => {
    abrir([cliente({ custo_ia_mes_usd: 2, custo_ia_percentual: 10 })]);
    expect(texto(el().querySelector('[data-tabela] [data-cliente]'))).toContain('R$ 11,00 (10% do limite)');
    expect(texto(el())).not.toContain('US$');
  });

  it('com a cotação gravada na tela Custos, converte por ela', () => {
    localStorage.setItem(CHAVE_COTACAO, '6');
    abrir([cliente({ custo_ia_mes_usd: 2, custo_ia_percentual: 10 })]);
    expect(texto(el().querySelector('[data-tabela] [data-cliente]'))).toContain('R$ 12,00 (10% do limite)');
  });
});

describe('CAK3.4 coluna Atenção', () => {
  it('sem nada que peça atenção, a coluna some; com atenção, vem logo depois do cliente', () => {
    abrir([cliente({ id: 11, nome: 'A' })]);
    expect(Array.from(el().querySelectorAll('[data-tabela] thead th')).map((t) => texto(t))).not.toContain('Atenção');
    TestBed.resetTestingModule();
    abrir([cliente({ id: 11, nome: 'A', atencao: ['falhas'] }), cliente({ id: 2, nome: 'B' })]);
    const cab = Array.from(el().querySelectorAll('[data-tabela] thead th')).map((t) => texto(t));
    expect(cab[0]).toBe('Cliente');
    expect(cab[1]).toBe('Atenção');
    expect(texto(el().querySelector('[data-tabela] [data-cliente]'))).toContain('Falhas');
    const linhas = el().querySelectorAll('[data-tabela] [data-cliente]');
    expect(linhas[0].querySelectorAll('td')[0].querySelectorAll('[data-selo]').length).toBe(1);
    expect(linhas[1].querySelectorAll('td').length).toBe(linhas[0].querySelectorAll('td').length);
  });
});

describe('CAK3.5 busca e ordenação no navegador', () => {
  const lista = () => [
    cliente({ id: 11, nome: 'Clínica Beta', dia_do_teste: 10, custo_ia_mes_usd: 1, atencao: ['falhas'] }),
    cliente({ id: 2, nome: 'Estética Alfa', dia_do_teste: 28, custo_ia_mes_usd: 9 }),
    cliente({ id: 3, nome: 'Clinica Gama', dia_do_teste: null, custo_ia_mes_usd: null }),
  ];

  it('a busca acha pelo nome sem diferenciar acento nem caixa, sem novo pedido ao servidor', () => {
    abrir(lista());
    const campo = el().querySelector<HTMLInputElement>('[data-busca]')!;
    campo.value = 'CLINICA';
    campo.dispatchEvent(new Event('input'));
    f.detectChanges();
    expect(nomes()).toEqual(['Clínica Beta', 'Clinica Gama']);
    campo.value = 'zzz';
    campo.dispatchEvent(new Event('input'));
    f.detectChanges();
    expect(texto(el().querySelector('[data-vazio-busca]'))).toContain('Nenhum cliente com esse nome');
  });

  it('ordena por nome, por fim do teste mais perto e por custo; a primeira opção é a ordem do servidor', () => {
    abrir(lista());
    const ordem = el().querySelector<HTMLSelectElement>('[data-ordem]')!;
    expect(nomes()).toEqual(['Clínica Beta', 'Estética Alfa', 'Clinica Gama']);
    const escolher = (v: string) => {
      ordem.value = v;
      ordem.dispatchEvent(new Event('change'));
      f.detectChanges();
    };
    escolher('nome');
    expect(nomes()).toEqual(['Clínica Beta', 'Clinica Gama', 'Estética Alfa']);
    escolher('dia');
    expect(nomes()).toEqual(['Estética Alfa', 'Clínica Beta', 'Clinica Gama']);
    escolher('custo');
    expect(nomes()).toEqual(['Estética Alfa', 'Clínica Beta', 'Clinica Gama']);
    escolher('servidor');
    expect(nomes()).toEqual(['Clínica Beta', 'Estética Alfa', 'Clinica Gama']);
  });
});

describe('CAK3.6 ações separadas e primeira coluna sem fundo de cabeçalho', () => {
  it('Ficha e Ver como ficam num bloco com espaço entre eles, e o th de linha tem fundo transparente', async () => {
    abrir([cliente({})]);
    const acoes = el().querySelector('[data-tabela] .clientes__acoes')!;
    expect(acoes.querySelector('[data-ficha]')).not.toBeNull();
    expect(acoes.querySelector('[data-ver-como]')).not.toBeNull();
    const ts = await lerArquivo('src/app/equipe/clientes.page.ts');
    expect(ts).toMatch(/\.clientes__acoes \{[^}]*gap:\s*var\(--otz-space-(xs|sm)\)/);
    expect(ts).toMatch(/\.clientes__tabela tbody th \{[^}]*background-color:\s*transparent/);
  });
});

describe('CAK3.7 acabamento: sessão, menu e bolhas (CSS)', () => {
  it('"Termos", "Sair" e "Trocar senha" têm área de botão (borda e preenchimento)', async () => {
    const css = await lerArquivo('src/app/layout/shell.css');
    expect(css).toMatch(/\.shell__sessao-acoes \.shell__link \{[^}]*padding:[^}]*border:[^}]*font-weight:\s*600/);
  });

  it('o grupo da equipe vem antes dos itens comuns no menu', async () => {
    const ts = await lerArquivo('src/app/layout/shell.ts');
    expect(ts.indexOf('data-grupo="deu-retorno"')).toBeLessThan(ts.indexOf('data-grupo="demonstracao"'));
    expect(ts.indexOf('data-grupo="demonstracao"')).toBeLessThan(ts.indexOf('@for (item of menuSolto(); track item.rota)'));
    expect(ts).toMatch(/ITENS_DEU_RETORNO[\s\S]*rota: '\/equipe\/cores'/);
    expect(ts.slice(ts.indexOf('const ITENS_ADMINISTRACAO'), ts.indexOf('const ITENS_DEU_RETORNO'))).not.toContain('/equipe/cores');
  });

  it('na conversa, o cliente fica à esquerda e a equipe (e a IA) à direita, como no WhatsApp', async () => {
    const css = await lerArquivo('src/app/atendimento/bolha/bolha-mensagem.css');
    expect(css).toMatch(/\.bolha-mensagem--contato \{\s*align-self:\s*flex-start/);
    expect(css).toMatch(/\.bolha-mensagem--atendente \{\s*align-self:\s*flex-end/);
    expect(css).toMatch(/\.bolha-mensagem--ia \{\s*align-self:\s*flex-end/);
    // o nome do contato fica sobre a bolha dele, à esquerda
    const aba = await lerArquivo('src/app/conversas/memoria/mensagens.tab.css');
    expect(aba).toMatch(/\.mensagens__autor \{[^}]*justify-content:\s*flex-start/);
  });
});

describe('CAK3.9 vocabulário', () => {
  it('as telas e o menu usam "Esperando a equipe", "Conversas (técnico)", "avisos de cobrança" e "atualização"', async () => {
    const shell = await lerArquivo('src/app/layout/shell.ts');
    expect(shell).toContain("rotulo: 'Esperando a equipe'");
    expect(shell).toContain("rotulo: 'Conversas (técnico)'");
    expect(shell).toContain("rotulo: 'Prévia dos avisos de cobrança'");
    const previa = await lerArquivo('src/app/equipe/previa-da-regua.page.ts');
    expect(previa).toContain('>Prévia dos avisos de cobrança</h1>');
    const lista = await lerArquivo('src/app/equipe/clientes.page.ts');
    expect(lista).not.toContain('Sem fotografia');
    expect(lista).not.toContain('são uma fotografia');
    for (const arq of ['atendimento/aguardando.page.ts', 'atendimento/atendimento-conversa.page.ts', 'app.routes.ts']) {
      expect(await lerArquivo('src/app/' + arq), arq).not.toContain('Aguardando colaborador');
    }
  });
});
