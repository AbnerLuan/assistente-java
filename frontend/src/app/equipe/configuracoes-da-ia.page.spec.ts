// Spec I2, CAI2.1 a CAI2.3: a tela Configurações › IA da equipe (regras fixas, modelos de segmento, ajustes padrão). API simulada; dados sintéticos.
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ConfiguracoesDaIaPage } from './configuracoes-da-ia.page';
import { diferencaDeTexto, trechosPendentes } from './diferenca-de-texto';

const BASE = '/api/equipe/ia';
let http: HttpTestingController;

const publicada = (versao: number, texto: string) => ({
  versao,
  texto,
  publicado_em: '2026-11-29T10:00:00Z',
  publicado_por: 'Ana',
  motivo: 'carga',
});
const regras = (podePublicar: boolean, rascunho: { texto: string } | null = null) => ({
  publicada: publicada(1, 'REGRA UM'),
  rascunho: rascunho && { ...rascunho, base_versao: 1, atualizado_em: '2026-11-29T11:00:00Z', atualizado_por: 'Ana' },
  pode_publicar: podePublicar,
  texto_max: 20000,
});

function abrir(podePublicar = true, rascunho: { texto: string } | null = null) {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  http = TestBed.inject(HttpTestingController);
  const f = TestBed.createComponent(ConfiguracoesDaIaPage);
  f.detectChanges();
  http.expectOne(`${BASE}/regras-fixas`).flush(regras(podePublicar, rascunho));
  http.expectOne(`${BASE}/regras-fixas/versoes`).flush([
    { versao: 2, publicado_em: '2026-11-29T12:00:00Z', publicado_por: 'Ana', motivo: 'segunda', tamanho: 10 },
    { versao: 1, publicado_em: '2026-11-29T10:00:00Z', publicado_por: null, motivo: 'carga', tamanho: 8 },
  ]);
  f.detectChanges();
  return f;
}
const q = (f: { nativeElement: HTMLElement }, s: string) => f.nativeElement.querySelector<HTMLElement>(s)!;
const clicar = (f: { nativeElement: HTMLElement; detectChanges(): void }, s: string) => {
  q(f, s).click();
  f.detectChanges();
};
function escrever(f: { detectChanges(): void }, el: HTMLElement, valor: string) {
  (el as HTMLInputElement).value = valor;
  el.dispatchEvent(new Event('input'));
  f.detectChanges();
}

describe('diferença de texto', () => {
  it('marca as linhas que saíram e as que entraram', () => {
    expect(diferencaDeTexto('a\nb\nc', 'a\nc\nd')).toEqual([
      { tipo: 'igual', texto: 'a' },
      { tipo: 'tirou', texto: 'b' },
      { tipo: 'igual', texto: 'c' },
      { tipo: 'pos', texto: 'd' },
    ]);
  });

  it('acha os trechos entre colchetes e ignora colchetes vazios', () => {
    expect(trechosPendentes('Oi [A JU ESCREVE] e []', 'sem nada')).toEqual(['[A JU ESCREVE]']);
  });
});

describe('CAI2.1: quem não é administrador vê e não publica', () => {
  afterEach(() => http.verify());

  it('sem o papel, a tela é de leitura: aviso, texto travado e sem botões de gravar', () => {
    const f = abrir(false);
    expect(q(f, '[data-somente-leitura]')).not.toBeNull();
    expect((q(f, '[data-texto-regras]') as HTMLTextAreaElement).readOnly).toBe(true);
    expect(q(f, '[data-salvar-rascunho]')).toBeNull();
    expect(q(f, '[data-publicar]')).toBeNull();
    expect(q(f, '[data-voltar]')).toBeNull();
    expect(q(f, '[data-ver-previa]')).not.toBeNull();
  });

  it('o administrador vê os botões e o texto publicado no campo', () => {
    const f = abrir(true);
    expect(q(f, '[data-somente-leitura]')).toBeNull();
    expect((q(f, '[data-texto-regras]') as HTMLTextAreaElement).value).toBe('REGRA UM');
    expect(q(f, '[data-salvar-rascunho]')).not.toBeNull();
    expect(q(f, '[data-contador]').textContent).toContain('8 de 20000');
  });

  it('403 administrador do servidor vira a frase para a equipe', () => {
    const f = abrir(true);
    escrever(f, q(f, '[data-texto-regras]'), 'REGRA NOVA');
    clicar(f, '[data-salvar-rascunho]');
    http.expectOne(`${BASE}/regras-fixas/rascunho`).flush({ detail: 'administrador' }, { status: 403, statusText: 'x' });
    f.detectChanges();
    expect(q(f, '[data-erro]').textContent).toContain('Só o administrador');
  });
});

describe('CAI2.2: publicar com motivo e voltar para uma versão', () => {
  afterEach(() => http.verify());

  it('Publicar avisa que vale para todos na hora, exige o motivo e manda texto, motivo e a versão de base', () => {
    const f = abrir(true);
    escrever(f, q(f, '[data-texto-regras]'), 'REGRA NOVA');
    clicar(f, '[data-publicar]');
    expect(q(f, '[data-confirmacao]').textContent).toContain('Vale para todos os clientes imediatamente');
    clicar(f, '[data-confirmar]');
    expect(q(f, '[data-erro-motivo]')).not.toBeNull();
    http.expectNone(`${BASE}/regras-fixas/publicar`);
    escrever(f, q(f, '[data-motivo]'), 'ajuste de tom');
    clicar(f, '[data-confirmar]');
    const r = http.expectOne(`${BASE}/regras-fixas/publicar`);
    expect(r.request.method).toBe('POST');
    expect(r.request.body).toEqual({ texto: 'REGRA NOVA', motivo: 'ajuste de tom', base_versao: 1 });
    r.flush({ versao: 2 });
    http.expectOne(`${BASE}/regras-fixas`).flush(regras(true));
    http.expectOne(`${BASE}/regras-fixas/versoes`).flush([]);
    f.detectChanges();
    expect(q(f, '[data-ok]').textContent).toContain('valem para todos');
  });

  it('"Voltar para esta versão" pede motivo e chama o voltar da versão escolhida', () => {
    const f = abrir(true);
    clicar(f, '[data-versao="2"] [data-voltar]');
    expect(q(f, '[data-confirmacao-titulo]').textContent).toContain('Voltar para a versão 2');
    escrever(f, q(f, '[data-motivo]'), 'a versão 2 piorou');
    clicar(f, '[data-confirmar]');
    const r = http.expectOne(`${BASE}/regras-fixas/versoes/2/voltar`);
    expect(r.request.body).toEqual({ motivo: 'a versão 2 piorou' });
    r.flush({ versao: 3 });
    http.expectOne(`${BASE}/regras-fixas`).flush(regras(true));
    http.expectOne(`${BASE}/regras-fixas/versoes`).flush([]);
  });

  it('a versão publicada não tem "Voltar"; a outra tem "Comparar" e mostra a diferença', () => {
    const f = abrir(true);
    expect(q(f, '[data-versao="1"] [data-voltar]')).toBeNull();
    clicar(f, '[data-versao="2"] [data-comparar]');
    http.expectOne(`${BASE}/regras-fixas/versoes/2`).flush(publicada(2, 'REGRA UM\nLINHA NOVA'));
    f.detectChanges();
    expect(q(f, '[data-diferenca]').textContent).toContain('LINHA NOVA');
  });

  it('Ver prévia mostra os blocos do contexto de exemplo sem gravar nada', () => {
    const f = abrir(true);
    clicar(f, '[data-ver-previa]');
    const r = http.expectOne(`${BASE}/regras-fixas/previa`);
    expect(r.request.body).toEqual({ texto: 'REGRA UM' });
    r.flush({ system: [{ type: 'text', text: 'REGRA UM' }, { type: 'text', text: '<instrucoes_da_empresa>x</instrucoes_da_empresa>' }] });
    f.detectChanges();
    expect(q(f, '[data-previa]').textContent).toContain('instrucoes_da_empresa');
  });

  it('rascunho começado na versão 1 com a 2 já publicada: publicar manda a base 1 e mostra o 409', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(ConfiguracoesDaIaPage);
    f.detectChanges();
    http.expectOne(`${BASE}/regras-fixas`).flush({
      publicada: publicada(2, 'REGRA DOIS'),
      rascunho: { texto: 'RASCUNHO SOBRE A UM', base_versao: 1, atualizado_em: '2026-11-29T11:00:00Z', atualizado_por: 'Ana' },
      pode_publicar: true,
      texto_max: 20000,
    });
    http.expectOne(`${BASE}/regras-fixas/versoes`).flush([]);
    f.detectChanges();
    clicar(f, '[data-publicar]');
    escrever(f, q(f, '[data-motivo]'), 'sobre a base velha');
    clicar(f, '[data-confirmar]');
    const r = http.expectOne(`${BASE}/regras-fixas/publicar`);
    expect(r.request.body.base_versao).toBe(1);
    r.flush({ detail: 'versao_mudou' }, { status: 409, statusText: 'x' });
    f.detectChanges();
    expect(q(f, '[data-erro]').textContent).toContain('Outra versão foi publicada');
  });

  it('o rascunho salvo volta no campo ao abrir a tela', () => {
    const f = abrir(true, { texto: 'EM ANDAMENTO' });
    expect((q(f, '[data-texto-regras]') as HTMLTextAreaElement).value).toBe('EM ANDAMENTO');
    expect(q(f, '[data-tem-rascunho]')).not.toBeNull();
  });
});

describe('CAI2.3: publicar modelo com trecho entre colchetes pede confirmação', () => {
  afterEach(() => http.verify());

  const modelo = (regrasDoSegmento: string) => ({
    nome: 'Estética',
    regras: regrasDoSegmento,
    instrucoes: 'Instruções',
    base_secoes: [{ chave: 'servicos', titulo: 'Serviços e preços', texto: 'Limpeza' }],
    retomadas: [{ apos_dias: 1, texto: 'Oi!' }],
    mensagem_transferencia: 'Já te retorno.',
    ajustes: {},
  });

  function abrirSegmento(regrasDoSegmento: string) {
    const f = abrir(true);
    clicar(f, '[data-aba="segmentos"]');
    http.expectOne(`${BASE}/segmentos`).flush([{ segmento: 'estetica', nome: 'Estética', versao: 1, com_rascunho: false, clientes: 2, numeros: 3 }]);
    http.expectOne(`${BASE}/ajustes-padrao`).flush({ publicada: null, valores: {}, campos: [], modelos: [], historico: [], pode_publicar: true });
    f.detectChanges();
    expect(q(f, '[data-segmento="estetica"]').textContent).toContain('2 clientes, 3 números');
    clicar(f, '[data-abrir-segmento]');
    http.expectOne(`${BASE}/segmentos/estetica`).flush({
      segmento: 'estetica',
      publicada: { ...modelo(regrasDoSegmento), versao: 1, publicado_em: '2026-11-29T10:00:00Z', publicado_por: null, motivo: 'carga' },
      rascunho: null,
      uso: { clientes: 2, numeros: 3 },
      pode_publicar: true,
      texto_max: 20000,
    });
    http.expectOne(`${BASE}/segmentos/estetica/versoes`).flush([]);
    f.detectChanges();
    return f;
  }

  it('com [ ... ] o aviso aparece, o botão diz "Publicar assim mesmo" e o corpo leva a confirmação', () => {
    const f = abrirSegmento('Regra [A JU ESCREVE]');
    expect(q(f, '[data-uso]').textContent).toContain('2 clientes');
    clicar(f, '[data-publicar]');
    expect(q(f, '[data-confirmacao]').textContent).toContain('[A JU ESCREVE]');
    expect(q(f, '[data-confirmar]').textContent).toContain('Publicar assim mesmo');
    escrever(f, q(f, '[data-motivo]'), 'primeira publicação');
    clicar(f, '[data-confirmar]');
    const r = http.expectOne(`${BASE}/segmentos/estetica/publicar`);
    expect(r.request.body.confirmar_texto_pendente).toBe(true);
    expect(r.request.body.motivo).toBe('primeira publicação');
    expect(r.request.body.base_versao).toBe(1);
    r.flush({ versao: 2 });
    http.expectOne(`${BASE}/segmentos/estetica`).flush({ segmento: 'estetica', publicada: null, rascunho: null, uso: { clientes: 2, numeros: 3 }, pode_publicar: true, texto_max: 20000 });
    http.expectOne(`${BASE}/segmentos/estetica/versoes`).flush([]);
    http.expectOne(`${BASE}/segmentos`).flush([]);
  });

  it('sem colchetes publica sem a confirmação extra', () => {
    const f = abrirSegmento('Regra limpa');
    clicar(f, '[data-publicar]');
    expect(q(f, '[data-confirmar]').textContent).toContain('Publicar');
    expect(q(f, '[data-confirmar]').textContent).not.toContain('assim mesmo');
    escrever(f, q(f, '[data-motivo]'), 'ajuste simples');
    clicar(f, '[data-confirmar]');
    const r = http.expectOne(`${BASE}/segmentos/estetica/publicar`);
    expect(r.request.body.confirmar_texto_pendente).toBe(false);
    r.flush({ versao: 2 });
    http.expectOne(`${BASE}/segmentos/estetica`).flush({ segmento: 'estetica', publicada: null, rascunho: null, uso: { clientes: 2, numeros: 3 }, pode_publicar: true, texto_max: 20000 });
    http.expectOne(`${BASE}/segmentos/estetica/versoes`).flush([]);
    http.expectOne(`${BASE}/segmentos`).flush([]);
  });
});

describe('ajustes padrão', () => {
  afterEach(() => http.verify());

  it('mostra os campos com explicação e publica os valores com o motivo', () => {
    const f = abrir(true);
    clicar(f, '[data-aba="ajustes"]');
    const campos = [
      { chave: 'agrupamento_s', rotulo: 'Tempo para juntar mensagens', explicacao: 'Espera o cliente terminar.', tipo: 'inteiro', minimo: 2, maximo: 120, padrao: 8 },
    ];
    http.expectOne(`${BASE}/ajustes-padrao`).flush({ publicada: null, valores: { agrupamento_s: 8 }, campos, modelos: [], historico: [], pode_publicar: true });
    f.detectChanges();
    expect(q(f, '[data-aba-ajustes]').textContent).toContain('Espera o cliente terminar.');
    escrever(f, q(f, '[data-ajuste="agrupamento_s"]'), '15');
    clicar(f, '[data-publicar]');
    escrever(f, q(f, '[data-motivo]'), 'mais tempo');
    clicar(f, '[data-confirmar]');
    const r = http.expectOne(`${BASE}/ajustes-padrao`);
    expect(r.request.method).toBe('PUT');
    expect(r.request.body).toEqual({ ajustes: { agrupamento_s: 15 }, motivo: 'mais tempo' });
    r.flush({ publicada: { versao: 1, publicado_em: 'x', publicado_por: 'Ana', motivo: 'mais tempo' }, valores: { agrupamento_s: 15 }, campos, modelos: [], historico: [], pode_publicar: true });
    f.detectChanges();
    expect(q(f, '[data-ok]').textContent).toContain('publicados');
  });
});

describe('CAI2.4: explicação de cada camada (ícone de ajuda)', () => {
  afterEach(() => http.verify());

  const dica = (f: { nativeElement: HTMLElement }, chave: string) => f.nativeElement.querySelector<HTMLElement>(`app-ajuda[data-ajuda="${chave}"]`);
  const descricao = (f: { nativeElement: HTMLElement }, chave: string) => {
    const b = dica(f, chave)!.querySelector('button')!;
    return document.getElementById(b.getAttribute('aria-describedby')!)!.textContent!.trim();
  };

  it('aba Regras fixas: ícone com nome acessível e o texto "valem para todos, na hora"', () => {
    const f = abrir(true);
    const b = dica(f, 'ia.camada.regras')!.querySelector('button')!;
    expect(b.getAttribute('aria-label')).toBe('Ajuda: Regras fixas');
    expect(descricao(f, 'ia.camada.regras')).toBe('Valem para todos os clientes, na hora em que são publicadas.');
  });

  it('aba Modelos de segmento: dois ícones, regras (na hora) e textos (copiados, só pelo Aplicar)', () => {
    const f = abrir(true);
    clicar(f, '[data-aba="segmentos"]');
    http.expectOne(`${BASE}/segmentos`).flush([]);
    http.expectOne(`${BASE}/ajustes-padrao`).flush({ publicada: null, valores: {}, campos: [], modelos: [], historico: [], pode_publicar: true });
    f.detectChanges();
    expect(descricao(f, 'ia.camada.segmento.regras')).toContain('Valem na hora para todos os números do segmento');
    const textos = descricao(f, 'ia.camada.segmento.textos');
    expect(textos).toContain('copiados quando o número nasce');
    expect(textos).toContain('Aplicar');
    expect(textos).toContain('que o cliente não mudou');
  });

  it('aba Ajustes padrão: diz com honestidade que ainda não são aplicados aos números', () => {
    const f = abrir(true);
    clicar(f, '[data-aba="ajustes"]');
    http.expectOne(`${BASE}/ajustes-padrao`).flush({ publicada: null, valores: {}, campos: [], modelos: [], historico: [], pode_publicar: true });
    f.detectChanges();
    expect(descricao(f, 'ia.camada.ajustes')).toContain('Ainda não são aplicados aos números');
  });

  it('abre ao focar o ícone e fecha com Esc (não depende do mouse)', async () => {
    const f = abrir(true);
    document.body.appendChild(f.nativeElement);
    const b = dica(f, 'ia.camada.regras')!.querySelector('button')!;
    b.focus();
    await new Promise((r) => setTimeout(r, 500));
    f.detectChanges();
    const abertos = () => Array.from(document.querySelectorAll('[role="tooltip"]')).filter((t) => ['open', 'instant-open'].includes(t.getAttribute('data-state') ?? ''));
    expect(abertos().length).toBe(1);
    expect(abertos()[0].textContent).toContain('Valem para todos os clientes');
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    await new Promise((r) => setTimeout(r, 50));
    f.detectChanges();
    expect(abertos().length).toBe(0);
    f.nativeElement.remove();
  });

  it('o diálogo de publicar o modelo diz o que vale na hora (regras) e o que só chega pelo Aplicar (textos)', () => {
    const f = abrir(true);
    clicar(f, '[data-aba="segmentos"]');
    http.expectOne(`${BASE}/segmentos`).flush([{ segmento: 'estetica', nome: 'Estética', versao: 1, com_rascunho: false, clientes: 2, numeros: 3 }]);
    http.expectOne(`${BASE}/ajustes-padrao`).flush({ publicada: null, valores: {}, campos: [], modelos: [], historico: [], pode_publicar: true });
    f.detectChanges();
    clicar(f, '[data-abrir-segmento]');
    http.expectOne(`${BASE}/segmentos/estetica`).flush({
      segmento: 'estetica',
      publicada: { nome: 'Estética', regras: 'R', instrucoes: 'I', base_secoes: [], retomadas: [], mensagem_transferencia: 'M', ajustes: {}, versao: 1, publicado_em: '2026-11-29T10:00:00Z', publicado_por: null, motivo: 'carga' },
      rascunho: null,
      uso: { clientes: 2, numeros: 3 },
      pode_publicar: true,
      texto_max: 20000,
    });
    http.expectOne(`${BASE}/segmentos/estetica/versoes`).flush([]);
    f.detectChanges();
    clicar(f, '[data-publicar]');
    const t = q(f, '[data-confirmacao]').textContent!;
    expect(t).toContain('As regras do segmento valem na hora para os 3 números de 2 clientes');
    expect(t).toContain('não mudam nos números que já existem');
    expect(t).toContain('Aplicar na ficha dele');
    expect(t).toContain('só nos campos que ele não mudou');
  });
});

// Spec X, lote 4 (CAX15.3): plural certo (1 cliente, 1 número) e o limite diário dos ajustes padrão em reais.
describe('CAX15.3 ajustes padrão em reais e plural', () => {
  afterEach(() => http.verify());

  it('o limite diário aparece em R$ e vai para a API em dólar; os limites saem em frase', () => {
    localStorage.setItem('assistente.cotacao_usd_brl', '5.5');
    const f = abrir(true);
    clicar(f, '[data-aba="ajustes"]');
    const campos = [
      { chave: 'limite_diario_usd', rotulo: 'Limite diário (US$)', explicacao: 'Teto por dia.', tipo: 'decimal', minimo: 0, maximo: null, padrao: 1 },
      { chave: 'agrupamento_s', rotulo: 'Tempo para juntar', explicacao: 'Espera.', tipo: 'inteiro', minimo: 2, maximo: 120, padrao: 8 },
    ];
    http.expectOne(`${BASE}/ajustes-padrao`).flush({ publicada: null, valores: { limite_diario_usd: 1, agrupamento_s: 8 }, campos, modelos: [], historico: [], pode_publicar: true });
    f.detectChanges();
    const aba = q(f, '[data-aba-ajustes]').textContent!;
    expect(aba).toContain('Limite diário de custo (R$)');
    expect(aba).not.toContain('US$');
    expect(aba).toContain('Padrão de fábrica: R$ 5,50.');
    expect(aba).toContain('Mínimo: R$ 0,00.');
    expect(aba).toContain('Entre 2 e 120.');
    expect(aba).not.toContain('—');
    expect((q(f, '[data-ajuste="limite_diario_usd"]') as HTMLInputElement).value).toBe('5,50');
    escrever(f, q(f, '[data-ajuste="limite_diario_usd"]'), '11');
    clicar(f, '[data-publicar]');
    escrever(f, q(f, '[data-motivo]'), 'mais folga');
    clicar(f, '[data-confirmar]');
    const r = http.expectOne(`${BASE}/ajustes-padrao`);
    expect(r.request.body).toEqual({ ajustes: { limite_diario_usd: 2, agrupamento_s: 8 }, motivo: 'mais folga' });
    r.flush({ publicada: null, valores: { limite_diario_usd: 2, agrupamento_s: 8 }, campos, modelos: [], historico: [], pode_publicar: true });
    localStorage.removeItem('assistente.cotacao_usd_brl');
  });
});
