// Spec Suporte, S2: a ficha do cliente e o registro de atendimento. API simulada (HttpTestingController); só dados sintéticos.
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import { FichaDoCliente } from '../core/api';
import { FichaClientePage } from './ficha-cliente.page';

const FICHA: FichaDoCliente = {
  cliente: { id: 7, nome: 'Clínica Sintética A', situacao: 'ativo', criado_em: '2026-09-01T10:00:00' },
  conta: {
    razao_social: 'Clínica A Ltda',
    documento: '00.000.000/0001-00',
    email_cobranca: 'cobranca@clinica-a.example',
    nicho: 'estetica',
    origem: 'equipe',
    aprovado_em: '2026-09-02T09:00:00',
    criado_em: '2026-09-01T10:00:00',
  },
  assinatura: {
    estado: 'ativa',
    plano: 'basico',
    plano_nome: 'Básico',
    preco_mensal_centavos: 29700,
    periodicidade: 'mensal',
    cortesia: false,
    teste_ate: null,
    criado_em: '2026-09-01T10:00:00',
    cobrancas: [
      { vencimento: '2026-11-05', valor_centavos: 29700, forma: 'pix', estado: 'pendente', pago_em: null },
      { vencimento: '2026-10-05', valor_centavos: 29700, forma: 'pix', estado: 'pago', pago_em: '2026-10-04T09:00:00' },
    ],
  },
  resumo: {
    assinatura: 'ativa',
    numeros_total: 2,
    numeros_conectados: 1,
    numero_pior_status: 'desconectado',
    numero_pior_status_em: '2026-10-15T13:50:00',
    ultima_recebida_em: '2026-10-15T13:00:00',
    falhas_24h: 1,
    esperando_agora: 0,
    custo_ia_mes_usd: 17,
    limite_custo_ia_usd: 20,
    custo_ia_percentual: 85,
    inicio_do_teste: null,
    dia_do_teste: null,
    minutos_de_suporte_mes: 20,
    calculado_em: '2026-10-15T14:29:00',
    atualizado_ha_s: 60,
    erro_em: null,
    atencao: ['numero_desconectado'],
  },
  avisos: { custo_ia_mes: { total: 1, ultimo_em: '2026-10-10T10:00:00' } },
  acessos: [
    { membro: 'Ju', modo: 'editar', motivo: 'conferir a pedido', aberto_em: '2026-10-10T10:00:00', encerrado_em: '2026-10-10T10:30:00', fim: '2026-10-10T10:30:00', aberturas: 1, situacao: 'encerrado' },
  ],
  suporte: {
    minutos_mes: 20,
    ultimos: [{ id: 7, em: '2026-10-14T09:00:00', canal: 'whatsapp', minutos: 20, resumo: 'Reconectar o número da recepção', membro: 'Ju' }],
  },
};

let http: HttpTestingController;
let f: ComponentFixture<FichaClientePage>;

const el = () => f.nativeElement as HTMLElement;
const q = <T extends Element>(s: string) => el().querySelector<T>(s);
const texto = (e: Element | null) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();

function digitar(id: string, valor: string): void {
  const i = q<HTMLInputElement | HTMLTextAreaElement>('#' + id)!;
  i.value = valor;
  i.dispatchEvent(new Event('input'));
  f.detectChanges();
}

function enviar(): void {
  q<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
  f.detectChanges();
}

function criar(): void {
  f = TestBed.createComponent(FichaClientePage);
  f.detectChanges();
}

beforeEach(() => {
  localStorage.clear();
  sessionStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: ActivatedRoute, useValue: { snapshot: { paramMap: convertToParamMap({ id: '7' }) } } },
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  // Spec D, D3: a leitura dos dados cadastrais (bloco da ficha e selo da cobrança) tem spec própria; aqui só se descarta
  http.match((r) => r.url.endsWith('/dados-cadastrais'));
  http.verify();
  localStorage.clear();
});

describe('Ficha do cliente (S2)', () => {
  // CAU5.9.2: "esperando a equipe" e "sem resposta agora" são dois indicadores, cada um no seu campo
  it('a ficha mostra "Esperando a equipe" (1) e "Sem resposta agora" (3) em linhas separadas', () => {
    criar();
    http.expectOne('/api/equipe/suporte/clientes/7').flush({ ...FICHA, resumo: { ...FICHA.resumo!, esperando_agora: 1, sem_resposta_agora: 3 } });
    f.detectChanges();
    expect(texto(q('[data-bloco=numeros] [data-esperando]'))).toBe('1');
    expect(texto(q('[data-bloco=numeros] [data-sem-resposta]'))).toBe('3');
    expect(texto(q('[data-bloco=numeros]'))).toContain('Esperando a equipe');
  });

  it('pede a ficha do cliente da rota e mostra os seis blocos', () => {
    criar();
    const r = http.expectOne('/api/equipe/suporte/clientes/7');
    expect(r.request.method).toBe('GET');
    r.flush(FICHA);
    f.detectChanges();

    expect(texto(q('h1'))).toBe('Clínica Sintética A');
    expect(texto(q('[data-bloco=conta]'))).toContain('Clínica A Ltda');
    expect(texto(q('[data-bloco=conta]'))).toContain('cobranca@clinica-a.example');
    expect(texto(q('[data-bloco=cobranca]'))).toContain('Básico');
    expect(texto(q('[data-bloco=cobranca]'))).toContain('R$ 297,00/mês');
    expect(el().querySelectorAll('[data-cobrancas] li').length).toBe(2);
    expect(texto(q('[data-bloco=numeros]'))).toContain('1 de 2');
    expect(texto(q('[data-bloco=limites]'))).toContain('R$ 93,50 de R$ 110,00 (85% do limite)');
    expect(texto(q('[data-avisos]'))).toContain('Custo de IA do mês: 1 no mês');
    expect(texto(q('[data-acessos]'))).toContain('Ju');
    expect(texto(q('[data-acessos]'))).toContain('conferir a pedido');
    expect(texto(q('[data-acessos]'))).toContain('10/10, 10:00 a 10:30');
    expect(texto(q('[data-minutos-mes]'))).toContain('20 min');
    expect(texto(q('[data-atendimentos]'))).toContain('Reconectar o número da recepção');
  });

  // Spec U5 lote 3, U7 (CAU5.7.9): as aberturas seguidas da mesma pessoa e modo chegam agrupadas do servidor; a lista mostra o período, quem, o modo e quantas aberturas, e marca o que ainda vale ou venceu
  it('CAU5.7.9 a lista de acessos mostra o período, a pessoa, o modo, as aberturas e a situação de cada grupo', () => {
    criar();
    http.expectOne('/api/equipe/suporte/clientes/7').flush({
      ...FICHA,
      acessos: [
        { membro: 'Administrador', modo: 'ver', motivo: null, aberto_em: '2026-11-30T07:29:00', encerrado_em: null, fim: null, aberturas: 3, situacao: 'aberto' },
        { membro: 'Administrador', modo: 'ver', motivo: null, aberto_em: '2026-11-29T07:29:00', encerrado_em: '2026-11-29T07:42:00', fim: '2026-11-29T07:42:00', aberturas: 12, situacao: 'encerrado' },
        { membro: 'Ju', modo: 'ver', motivo: null, aberto_em: '2026-11-28T09:00:00', encerrado_em: null, fim: '2026-11-28T10:00:00', aberturas: 1, situacao: 'vencido' },
      ],
    });
    f.detectChanges();
    const linhas = Array.from(el().querySelectorAll('[data-acessos] [data-acesso]')).map((l) => texto(l));
    expect(linhas).toEqual([
      '30/11, desde 07:29 · Administrador · só ver · 3 aberturas · aberto',
      '29/11, 07:29 a 07:42 · Administrador · só ver · 12 aberturas',
      '28/11, 09:00 a 10:00 · Ju · só ver · 1 abertura · venceu sem encerrar',
    ]);
    expect(el().querySelectorAll('[data-acesso][data-situacao="aberto"]').length).toBe(1);
    expect(el().querySelectorAll('[data-acesso][data-situacao="vencido"]').length).toBe(1);
  });

  it('a ficha não tem ação de cobrança: só o link para a tela "Cobrança" do cliente', () => {
    criar();
    http.expectOne('/api/equipe/suporte/clientes/7').flush(FICHA);
    f.detectChanges();
    expect(texto(q('[data-cobranca-link]'))).toContain('Abrir cobrança');
    expect(q('[data-cobranca-link] a')?.getAttribute('href')).toBe('/equipe/clientes/7/cobranca');
    expect(el().querySelectorAll('[data-bloco=cobranca] button').length).toBe(0);
  });

  it('sem conta, sem assinatura e sem fotografia mostra os avisos de vazio', () => {
    criar();
    http.expectOne('/api/equipe/suporte/clientes/7').flush({ ...FICHA, conta: null, assinatura: null, resumo: null, avisos: {}, acessos: [], suporte: { minutos_mes: 0, ultimos: [] } });
    f.detectChanges();
    expect(q('[data-sem-conta]')).not.toBeNull();
    expect(q('[data-sem-assinatura]')).not.toBeNull();
    expect(q('[data-sem-fotografia]')).not.toBeNull();
    expect(q('[data-sem-avisos]')).not.toBeNull();
    expect(q('[data-sem-atendimentos]')).not.toBeNull();
  });

  it('cliente que não existe (404) mostra o erro e não a ficha', () => {
    criar();
    http.expectOne('/api/equipe/suporte/clientes/7').flush({ detail: 'Cliente não encontrado' }, { status: 404, statusText: 'Not Found' });
    f.detectChanges();
    expect(texto(q('[data-erro]'))).toContain('Cliente não encontrado');
    expect(q('[data-bloco=conta]')).toBeNull();
  });

  it('o aviso de dado de saúde fica sempre à vista, junto do campo do resumo (D7)', () => {
    criar();
    http.expectOne('/api/equipe/suporte/clientes/7').flush(FICHA);
    f.detectChanges();
    expect(texto(q('[data-aviso-saude]'))).toContain('Não escreva nome de paciente, telefone nem assunto de saúde');
    expect(q('#atendimento-resumo')!.getAttribute('maxlength')).toBe('500');
    expect(q('#atendimento-resumo')!.getAttribute('aria-describedby')).toBe('atendimento-aviso');
  });

  it('minutos fora de 1 a 480 ou resumo vazio não chama a API e marca os campos', () => {
    criar();
    http.expectOne('/api/equipe/suporte/clientes/7').flush(FICHA);
    f.detectChanges();
    digitar('atendimento-minutos', '481');
    digitar('atendimento-resumo', '   ');
    enviar();
    http.expectNone('/api/equipe/suporte/clientes/7/atendimentos');
    expect(texto(q('[data-erro-registro]'))).toContain('Corrija os campos marcados');
    expect(el().querySelectorAll('.otz-campo--invalido').length).toBe(2);
  });

  it('envia o registro do contrato, mostra o sucesso, limpa o formulário e relê a ficha', () => {
    criar();
    http.expectOne('/api/equipe/suporte/clientes/7').flush(FICHA);
    f.detectChanges();
    digitar('atendimento-minutos', '15');
    digitar('atendimento-resumo', ' Ajuda com o QR code ');
    const sel = q<HTMLSelectElement>('#atendimento-canal')!;
    sel.value = 'ligacao';
    sel.dispatchEvent(new Event('change'));
    enviar();
    const r = http.expectOne('/api/equipe/suporte/clientes/7/atendimentos');
    expect(r.request.method).toBe('POST');
    expect(r.request.body).toEqual({ canal: 'ligacao', minutos: 15, resumo: 'Ajuda com o QR code' });
    r.flush({ id: 8, em: '2026-10-15T14:30:00', canal: 'ligacao', minutos: 15 }, { status: 201, statusText: 'Created' });
    f.detectChanges();
    expect(texto(q('[data-feito]'))).toContain('Atendimento registrado');
    expect(q<HTMLTextAreaElement>('#atendimento-resumo')!.value).toBe('');
    http.expectOne('/api/equipe/suporte/clientes/7').flush({ ...FICHA, suporte: { minutos_mes: 35, ultimos: FICHA.suporte.ultimos } });
    f.detectChanges();
    expect(texto(q('[data-minutos-mes]'))).toContain('35 min');
  });

  it('mostra o erro do servidor e mantém o que foi digitado', () => {
    criar();
    http.expectOne('/api/equipe/suporte/clientes/7').flush(FICHA);
    f.detectChanges();
    digitar('atendimento-minutos', '15');
    digitar('atendimento-resumo', 'texto');
    enviar();
    http.expectOne('/api/equipe/suporte/clientes/7/atendimentos').flush({ detail: 'Cliente não encontrado' }, { status: 404, statusText: 'Not Found' });
    f.detectChanges();
    expect(texto(q('[data-erro-registro]'))).toContain('Cliente não encontrado');
    expect(q<HTMLTextAreaElement>('#atendimento-resumo')!.value).toBe('texto');
  });

  it('o resumo digitado não vai para o armazenamento do navegador', () => {
    criar();
    http.expectOne('/api/equipe/suporte/clientes/7').flush(FICHA);
    f.detectChanges();
    digitar('atendimento-resumo', 'SENTINELA-DO-RESUMO');
    expect(JSON.stringify({ ...localStorage })).not.toContain('SENTINELA-DO-RESUMO');
    expect(JSON.stringify({ ...sessionStorage })).not.toContain('SENTINELA-DO-RESUMO');
  });
});
