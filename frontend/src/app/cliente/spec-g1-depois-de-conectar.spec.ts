// Spec G1: depois de conectar pelo QR, o sucesso e o próximo passo (CAG1.1 a CAG1.3). Componente real, API simulada, dados sintéticos.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Numero } from '../core/api';
import { estabilizar, texto } from '../test/spec40';
import { INTERVALO_DO_QR_MS } from './qr-tela-cheia';
import { PAINEL_DE_OPERACAO, PainelDoCliente, PainelDoClienteService } from './painel-do-cliente.service';
import { TERMO_DE_RISCO, WhatsappPage } from './whatsapp.page';

@Component({ template: '' })
class Vazio {}

const NUMERO: Numero = {
  id: 7,
  instancia: 'atend-c2-1',
  apelido: 'Seu WhatsApp',
  telefone: '5500000000007',
  status: 'desconectado',
  status_em: '2026-10-15T10:00:00',
  principal: false,
  ativo: true,
  destino_padrao: null,
  conversas: 0,
};
const TERMO = { documento: TERMO_DE_RISCO, titulo: 'Termo', versao: '1', sha256: 'abc', exige_novo_aceite: false };
const ACEITE = { documento: TERMO_DE_RISCO, versao: '1', aceito_em: '2026-10-15T09:00:00', origem: 'painel' };

function painelCom(instrucoesFeitas: boolean | null): PainelDoCliente {
  return {
    ...PAINEL_DE_OPERACAO,
    modo: 'cliente',
    cliente: { nome: 'Negócio Exemplo', nome_exibicao: null, tem_logo: false },
    responsavel: true,
    menu: ['inicio', 'whatsapp', 'configurar'],
    primeiros_passos:
      instrucoesFeitas === null
        ? null
        : [
            { passo: 'termo', feito: true },
            { passo: 'conectar', feito: false },
            { passo: 'instrucoes', feito: instrucoesFeitas },
            { passo: 'teste', feito: false },
          ],
  };
}

let http: HttpTestingController;

async function abrirComQr(painel: PainelDoCliente): Promise<{ el: HTMLElement; fixture: ComponentFixture<WhatsappPage> }> {
  vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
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
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set(painel);
  const fixture = TestBed.createComponent(WhatsappPage);
  fixture.detectChanges();
  await estabilizar(fixture, 2);
  http.expectOne('/api/numeros').flush([NUMERO]);
  http.expectOne('/api/conta').flush({ prefixo_conexao: 'atend-c2-' });
  http.expectOne('/api/conta/termos').flush([TERMO]);
  http.expectOne('/api/conta/aceites').flush([ACEITE]);
  await estabilizar(fixture, 2);
  const el = fixture.nativeElement as HTMLElement;
  (el.querySelector('[data-reconectar]') as HTMLButtonElement).click();
  await estabilizar(fixture);
  http.expectOne('/api/numeros/7/reconectar').flush({ status: 'conectando', qr: { base64: 'data:image/png;base64,Q' } });
  await estabilizar(fixture);
  return { el, fixture };
}

async function conectar(fixture: ComponentFixture<WhatsappPage>): Promise<void> {
  await vi.advanceTimersByTimeAsync(INTERVALO_DO_QR_MS);
  http.expectOne('/api/numeros/7/qr').flush({ status: 'conectado', qr: null });
  await estabilizar(fixture);
}

afterEach(() => {
  localStorage.clear();
  vi.useRealTimers();
});

describe('G1: depois de conectar', () => {
  it('CAG1.1: IA nunca configurada: o QR vira "WhatsApp conectado!" com o número, o apoio e "Configurar a IA", que leva à configuração', async () => {
    const { el, fixture } = await abrirComQr(painelCom(false));
    await conectar(fixture);
    expect(el.querySelector('[data-qr]')).toBeNull();
    expect(el.querySelector('[data-passos]')).toBeNull();
    expect(texto(el.querySelector('[data-sucesso] [data-conectado]'))).toBe('WhatsApp conectado!');
    expect(texto(el.querySelector('[data-telefone-conectado]'))).toBe('(00) 00000-0007');
    expect(texto(el.querySelector('[data-qr-tela] [data-proximo-passo]'))).toBe(
      'A IA ainda não está respondendo. Falta dizer como ela deve atender.',
    );
    const principal = el.querySelector('[data-qr-tela] [data-concluir]') as HTMLButtonElement;
    expect(texto(principal)).toBe('Configurar a IA');
    // não fecha sozinho
    await vi.advanceTimersByTimeAsync(INTERVALO_DO_QR_MS * 3);
    expect(el.querySelector('[data-qr-tela]')).not.toBeNull();
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigateByUrl');
    principal.click();
    await estabilizar(fixture);
    expect(navegar).toHaveBeenCalledWith('/cliente/configurar?etapa=sabe');
    expect(el.querySelector('[data-qr-tela]')).toBeNull();
    fixture.destroy();
  });

  it('CAG1.2: IA já configurada: "Ir para o Início" e o texto de que a IA volta a responder; "Fechar" só fecha', async () => {
    const { el, fixture } = await abrirComQr(painelCom(true));
    await conectar(fixture);
    expect(texto(el.querySelector('[data-qr-tela] [data-proximo-passo]'))).toBe('Pronto. A IA volta a responder neste número.');
    const principal = el.querySelector('[data-qr-tela] [data-concluir]') as HTMLButtonElement;
    expect(texto(principal)).toBe('Ir para o Início');
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigateByUrl');
    (el.querySelector('[data-fechar-conectado]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    expect(navegar).not.toHaveBeenCalled();
    expect(el.querySelector('[data-qr-tela]')).toBeNull();
    fixture.destroy();
  });

  it('CAG1.2: sem o passo no painel (já concluído), vale "Ir para o Início"', async () => {
    const { el, fixture } = await abrirComQr(painelCom(null));
    await conectar(fixture);
    expect(texto(el.querySelector('[data-qr-tela] [data-concluir]'))).toBe('Ir para o Início');
    fixture.destroy();
  });

  it('CAG1.3: ao fechar e voltar a Meu WhatsApp com a IA não configurada, o aviso de sucesso com o próximo passo aparece; configurada, não', async () => {
    const { el, fixture } = await abrirComQr(painelCom(false));
    expect(el.querySelector('[data-proximo-passo]')).toBeNull();
    await conectar(fixture);
    (el.querySelector('[data-fechar-conectado]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    http.expectOne('/api/numeros').flush([{ ...NUMERO, status: 'conectado' }]);
    http.expectOne('/api/cliente/painel').flush(painelCom(false));
    await estabilizar(fixture);
    const aviso = el.querySelector('[data-proximo-passo]') as HTMLElement;
    expect(aviso.getAttribute('role')).toBe('status');
    expect(texto(aviso)).toContain('WhatsApp conectado!');
    expect(texto(aviso)).toContain('Falta dizer como ela deve atender.');
    expect(texto(el.querySelector('[data-configurar-ia]'))).toBe('Configurar a IA');
    fixture.destroy();
  });

  it('CAG1.3: IA já configurada: nenhum aviso de próximo passo na página', async () => {
    const { el, fixture } = await abrirComQr(painelCom(true));
    await conectar(fixture);
    (el.querySelector('[data-fechar-conectado]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    http.expectOne('/api/numeros').flush([{ ...NUMERO, status: 'conectado' }]);
    http.expectOne('/api/cliente/painel').flush(painelCom(true));
    await estabilizar(fixture);
    expect(el.querySelector('[data-proximo-passo]')).toBeNull();
    fixture.destroy();
  });

  it('sem "configurar" nem "inicio" no menu: o sucesso fica só com "Fechar" e o aviso da página sem o link', async () => {
    const { el, fixture } = await abrirComQr({ ...painelCom(false), menu: ['whatsapp'] });
    await conectar(fixture);
    expect(el.querySelector('[data-qr-tela] [data-concluir]')).toBeNull();
    expect(el.querySelector('[data-fechar-conectado]')).not.toBeNull();
    (el.querySelector('[data-fechar-conectado]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    http.expectOne('/api/numeros').flush([{ ...NUMERO, status: 'conectado' }]);
    http.expectOne('/api/cliente/painel').flush({ ...painelCom(false), menu: ['whatsapp'] });
    await estabilizar(fixture);
    expect(el.querySelector('[data-proximo-passo]')).not.toBeNull();
    expect(el.querySelector('[data-configurar-ia]')).toBeNull();
    fixture.destroy();
  });
});
