// Spec W, entrega W4: o passo do termo (CAW4.1 a CAW4.7). Um nome só, o aviso só para quem aceitou uma versão anterior que agora exige novo aceite, o apoio do passo por papel
// e o cartão de conectar sem botão apagado. Componentes reais, API simulada, dados sintéticos.
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { estabilizar, lerArquivo, texto } from '../test/spec40';
import { InicioPage } from './inicio.page';
import { PAINEL_DE_OPERACAO, PainelDoCliente, PainelDoClienteService } from './painel-do-cliente.service';
import { AVISO_DO_TERMO_ATUALIZADO, TERMO_DE_RISCO, WhatsappPage, termoEmDia } from './whatsapp.page';

@Component({ template: '' })
class Vazio {}

const PAINEL: PainelDoCliente = {
  ...PAINEL_DE_OPERACAO,
  modo: 'cliente',
  cliente: { nome: 'Clínica Exemplo', nome_exibicao: null, tem_logo: false },
  responsavel: true,
  menu: ['inicio', 'whatsapp', 'conta'],
  primeiros_passos: [
    { passo: 'termo', feito: false },
    { passo: 'conectar', feito: false },
    { passo: 'instrucoes', feito: false },
    { passo: 'teste', feito: false },
  ],
};

const TERMO = { documento: TERMO_DE_RISCO, titulo: 'Termo de conexão do WhatsApp', versao: '2', sha256: 'abc', exige_novo_aceite: false };
const ACEITE_V1 = { documento: TERMO_DE_RISCO, versao: '1', aceito_em: '2026-10-15T09:00:00', origem: 'painel' };

let http: HttpTestingController;

function preparar(painel: PainelDoCliente = PAINEL): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [provideRouter([{ path: '**', component: Vazio }]), provideHttpClient(), provideHttpClientTesting()],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set(painel);
}

async function abrirWhatsapp(termo: typeof TERMO, aceites: unknown[]): Promise<HTMLElement> {
  const fixture = TestBed.createComponent(WhatsappPage);
  fixture.detectChanges();
  await estabilizar(fixture, 2);
  http.expectOne('/api/numeros').flush([]);
  http.expectOne('/api/conta').flush({ prefixo_conexao: 'atend-c2-' });
  http.expectOne('/api/conta/termos').flush([termo]);
  http.expectOne('/api/conta/aceites').flush(aceites);
  await estabilizar(fixture, 2);
  http.match(`/api/conta/termos/${TERMO_DE_RISCO}/2`).forEach((r) => r.flush('Texto sintético.'));
  await estabilizar(fixture, 2);
  return fixture.nativeElement as HTMLElement;
}

async function abrirInicio(painel: PainelDoCliente): Promise<HTMLElement> {
  preparar(painel);
  const fixture = TestBed.createComponent(InicioPage);
  fixture.detectChanges();
  await estabilizar(fixture, 2);
  http.expectOne((r) => r.url === '/api/cliente/inicio').flush({
    periodo: { desde: '2026-10-09', ate: '2026-10-15' },
    atendidas: 0,
    fora_do_horario: 0,
    primeira_resposta_mediana_s: null,
    esperando_agora: 0,
    sem_resposta_agora: 0,
    passadas_para_a_equipe: 0,
    anterior: { atendidas: 0, fora_do_horario: 0, primeira_resposta_mediana_s: null },
    retomadas: null,
    proximos_passos: null,
  });
  await estabilizar(fixture);
  return fixture.nativeElement as HTMLElement;
}

afterEach(() => localStorage.clear());

describe('W4: o termo tem um nome só (CAW4.1)', () => {
  it('nenhum arquivo do painel do cliente, da conta ou da equipe usa os nomes antigos', async () => {
    const arquivos = [
      'cliente/inicio.page.ts',
      'cliente/whatsapp.page.ts',
      'cliente/conta.page.ts',
      'conta/termos.page.ts',
      'numeros/novo-numero.dialog.ts',
      'equipe/aceite-manual.page.ts',
    ];
    for (const arquivo of arquivos) {
      let codigo = '';
      try {
        codigo = await lerArquivo(`src/app/${arquivo}`);
      } catch {
        continue;
      }
      expect(codigo, arquivo).not.toMatch(/termo de uso do WhatsApp|Termo de risco da conexão|termo de risco/i);
    }
  });

  it('o passo do Início usa o nome do manifesto', async () => {
    const el = await abrirInicio(PAINEL);
    expect(texto(el.querySelector('[data-passo="termo"]'))).toContain('Aceitar o termo de conexão do WhatsApp');
  });
});

describe('W4: em dia pela regra do servidor', () => {
  it('aceitou a vigente, ou uma anterior sem novo aceite exigido: em dia; nunca aceitou ou anterior com novo aceite exigido: pendente', () => {
    expect(termoEmDia(TERMO, [])).toBe(false);
    expect(termoEmDia(TERMO, [ACEITE_V1])).toBe(true);
    expect(termoEmDia({ ...TERMO, exige_novo_aceite: true }, [ACEITE_V1])).toBe(false);
    expect(termoEmDia({ ...TERMO, exige_novo_aceite: true }, [{ ...ACEITE_V1, versao: '2' }])).toBe(true);
    expect(termoEmDia(TERMO, [{ ...ACEITE_V1, documento: 'outro' }])).toBe(false);
  });
});

describe('W4: Meu WhatsApp (CAW4.2, CAW4.3, CAW4.4)', () => {
  it('CAW4.2: aceitou a 1 e a vigente não exige novo aceite: sem termo e com "Mostrar o código" ativo', async () => {
    preparar();
    const el = await abrirWhatsapp(TERMO, [ACEITE_V1]);
    expect(el.querySelector('[data-termo]')).toBeNull();
    expect((el.querySelector('[data-conectar]') as HTMLButtonElement).disabled).toBe(false);
  });

  it('CAW4.3: aceitou a 1 e a vigente exige novo aceite: o termo com o aviso de atualização', async () => {
    preparar();
    const el = await abrirWhatsapp({ ...TERMO, exige_novo_aceite: true }, [ACEITE_V1]);
    expect(el.querySelector('[data-termo]')).not.toBeNull();
    expect(texto(el.querySelector('[data-termo-atualizado]'))).toBe(AVISO_DO_TERMO_ATUALIZADO);
    expect(AVISO_DO_TERMO_ATUALIZADO).toBe('Atualizamos este termo. Leia e aceite de novo para continuar.');
  });

  it('CAW4.4: nunca aceitou: o termo aparece sem o aviso de atualização', async () => {
    preparar();
    const el = await abrirWhatsapp({ ...TERMO, exige_novo_aceite: true }, []);
    expect(el.querySelector('[data-termo]')).not.toBeNull();
    expect(el.querySelector('[data-termo-atualizado]')).toBeNull();
  });

  it('CAW4.5: com o termo pendente não há botão desabilitado e aparece a linha do que vem depois (recepção também)', async () => {
    preparar({ ...PAINEL, responsavel: false });
    const el = await abrirWhatsapp(TERMO, []);
    expect(Array.from(el.querySelectorAll('button')).filter((b) => b.disabled)).toHaveLength(0);
    expect(el.querySelector('[data-conectar]')).toBeNull();
    expect(texto(el.querySelector('[data-depois-do-termo]'))).toBe('Depois de aceitar o termo, você conecta o WhatsApp aqui, em 2 minutos.');
    expect(el.querySelector('[data-aceitar]')).toBeNull();
    expect(texto(el.querySelector('[data-so-responsavel]'))).toContain('Peça ao responsável da conta');
  });
});

describe('W4: o apoio do passo do Início por papel (CAW4.7)', () => {
  it('o responsável lê "Leia e aceite, leva um minuto."', async () => {
    const el = await abrirInicio(PAINEL);
    expect(texto(el.querySelector('[data-passo="termo"]'))).toContain('Leia e aceite, leva um minuto.');
  });

  it('a recepção lê "Peça ao responsável da conta para aceitar."', async () => {
    const el = await abrirInicio({ ...PAINEL, responsavel: false });
    const passo = texto(el.querySelector('[data-passo="termo"]'));
    expect(passo).toContain('Peça ao responsável da conta para aceitar.');
    expect(passo).not.toContain('leva um minuto');
  });
});
