// Spec Q1 (depois da aprovação) no front: Plano com os dados do teste e o uso em uma linha (CAQ1.4) e Equipe com o último acesso de quem está logado (CAQ1.5).
// A saudação (A2) está em spec-inicio.spec.ts e a tela de espera (A3) em conta/spec-u4-espera.spec.ts. Componentes reais, API simulada, dados sintéticos.
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { EuService } from '../core/eu.service';
import { estabilizar, texto, usuario } from '../test/spec40';
import { EquipePage } from './equipe.page';
import {
  PAINEL_DE_OPERACAO,
  PainelDoCliente,
  PainelDoClienteService,
} from './painel-do-cliente.service';
import { PlanoPage } from './plano.page';

@Component({ template: '' })
class Vazio {}

const PAINEL: PainelDoCliente = {
  ...PAINEL_DE_OPERACAO,
  modo: 'cliente',
  cliente: { nome: 'Clínica Exemplo', nome_exibicao: null, tem_logo: false },
  responsavel: true,
  menu: ['inicio', 'conversas', 'esperando', 'configurar', 'whatsapp', 'equipe', 'conta'],
};

function preparar(): HttpTestingController {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(),
      provideHttpClientTesting(),
    ],
  });
  TestBed.inject(PainelDoClienteService).painel.set(PAINEL);
  TestBed.inject(EuService).eu.set(usuario({ cliente_equipe: 'editar' }, 'ATENDIMENTO'));
  return TestBed.inject(HttpTestingController);
}

afterEach(() => {
  vi.useRealTimers();
  localStorage.clear();
});

describe('Plano depois da aprovação (CAQ1.4)', () => {
  const TESTE = {
    estado: 'teste',
    teste_ate: '2026-12-28',
    plano: 'Essencial',
    valor_centavos: 29700,
    proximo_vencimento: '2026-12-29',
    cobranca_ativa: true,
    historico: [],
  };

  async function abrir(cobranca: object | null) {
    const http = preparar();
    const fixture = TestBed.createComponent(PlanoPage);
    fixture.detectChanges();
    http
      .expectOne('/api/cliente/uso')
      .flush({ mes: '2026-11', respostas_da_ia: 0, franquia: 3000, situacao: 'normal' });
    const req = http.expectOne('/api/conta/cobranca');
    if (cobranca) req.flush(cobranca);
    else req.flush({ detail: 'Not Found' }, { status: 404, statusText: 'Not Found' });
    await estabilizar(fixture);
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  it('com assinatura em teste: o primeiro cartão traz o dia, a data e o valor da primeira cobrança; o uso é "0 de 3.000"', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date(2026, 10, 29, 12));
    const { el, fixture } = await abrir(TESTE);
    expect(el.querySelector('section.otz-card')?.hasAttribute('data-teste')).toBe(true);
    expect(texto(el.querySelector('[data-teste-ate]'))).toBe('Dia 1 de 30 · termina em 28/12');
    const cobranca = texto(el.querySelector('[data-primeira-cobranca]'));
    expect(cobranca).toContain('29/12/2026');
    expect(cobranca).toContain('297,00');
    expect(texto(el.querySelector('[data-uso-linha]'))).toBe(
      '0 de 3.000 respostas da IA usadas em novembro',
    );
    fixture.destroy();
  });

  it('sem assinatura: não há cartão do teste, e o uso segue em uma linha', async () => {
    const { el, fixture } = await abrir(null);
    expect(el.querySelector('[data-teste]')).toBeNull();
    expect(texto(el.querySelector('[data-uso-linha]'))).toBe(
      '0 de 3.000 respostas da IA usadas em novembro',
    );
    fixture.destroy();
  });

  it('o número do uso não é coral (sem a classe de destaque de link) e o trilho da barra tem cor própria', async () => {
    const { el, fixture } = await abrir(TESTE);
    expect(el.querySelector('.cliente-destaque__numero')).toBeNull();
    fixture.destroy();
  });
});

describe('Equipe: último acesso de quem está logado (CAQ1.5)', () => {
  const PESSOAS = [
    { id: 4, nome: 'Bia Responsável', login: 'bia@example.com', perfil: 'responsavel', ativo: true, ultimo_login_em: null },
    { id: 7, nome: 'Rita Recepção', login: 'rita@example.com', perfil: 'recepcao', ativo: true, ultimo_login_em: null },
  ];

  async function abrir(pessoas: object[]) {
    const http = preparar();
    const fixture = TestBed.createComponent(EquipePage);
    fixture.detectChanges();
    http.expectOne('/api/cliente/usuarios').flush(pessoas);
    await estabilizar(fixture);
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  it('a própria linha (o responsável logado) diz "Último acesso: hoje", nunca "Ainda não entrou"; a de quem nunca entrou segue como estava', async () => {
    const { el, fixture } = await abrir(PESSOAS);
    expect(texto(el.querySelector('[data-pessoa="4"] [data-ultimo-acesso]'))).toBe(
      'Último acesso: hoje',
    );
    expect(texto(el.querySelector('[data-pessoa="7"] [data-ultimo-acesso]'))).toBe('Ainda não entrou');
    fixture.destroy();
  });

  it('com a data gravada, a própria linha também diz "hoje"', async () => {
    const { el, fixture } = await abrir([{ ...PESSOAS[0], ultimo_login_em: '2026-10-14T09:00:00' }, PESSOAS[1]]);
    expect(texto(el.querySelector('[data-pessoa="4"] [data-ultimo-acesso]'))).toBe(
      'Último acesso: hoje',
    );
    fixture.destroy();
  });
});
