// Spec X, lote 3 (CAX10.2 e CAX10.4): o número acompanhado (motivo "sombra") aparece com a mesma frase no Meu WhatsApp e na lista de Conversas, sem "Desligado" nem "modo".
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { ConversaAtendimento, Numero } from '../core/api';
import { AbaConexao } from '../numeros/numero/aba-conexao';
import { estabilizar, texto } from '../test/spec40';
import { ConversasPage } from './conversas.page';
import { PAINEL_DE_OPERACAO, PainelDoCliente, PainelDoClienteService } from './painel-do-cliente.service';
import { ROTULO_IA_ACOMPANHADA } from './rotulos-do-cliente';

@Component({ template: '' })
class Vazio {}

const FRASE = 'Não: a IA sugere, a equipe acompanha';
const PROIBIDO = /\bDesligado\b|\bmodo\b/i;

const NUMERO: Numero = {
  id: 7,
  instancia: 'atend-x3-1',
  apelido: 'Recepção',
  telefone: '5500000000007',
  status: 'conectado',
  status_em: '2026-10-15T10:00:00',
  principal: true,
  ativo: true,
  destino_padrao: null,
  conversas: 0,
};

const PAINEL: PainelDoCliente = {
  ...PAINEL_DE_OPERACAO,
  modo: 'cliente',
  cliente: { nome: 'Negócio Exemplo', nome_exibicao: null, tem_logo: false },
  responsavel: true,
  menu: ['inicio', 'whatsapp', 'configurar', 'conversas'],
  numeros_limite: 3,
  ia_por_numero: [{ numero_id: 7, apelido: 'Recepção', principal: true, conexao: 'conectado', com_servicos: true, responde: false, motivo: 'sombra', frase: FRASE }],
};

let http: HttpTestingController;

function preparar(): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({ providers: [provideRouter([{ path: '**', component: Vazio }]), provideHttpClient(), provideHttpClientTesting()] });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set(PAINEL);
}

afterEach(() => localStorage.clear());

describe('CAX10.2: o acompanhado nas telas do cliente', () => {
  it('Meu WhatsApp diz a frase do servidor e nenhuma palavra proibida', async () => {
    preparar();
    const fixture = TestBed.createComponent(AbaConexao);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.expectOne('/api/numeros').flush([NUMERO]);
    http.expectOne('/api/conta').flush({ prefixo_conexao: 'atend-x3-' });
    http.expectOne('/api/conta/termos').flush([]);
    http.expectOne('/api/conta/aceites').flush([]);
    await estabilizar(fixture, 3);
    const el = fixture.nativeElement as HTMLElement;
    expect(texto(el.querySelector('[data-ia-frase]'))).toBe(`A IA responde neste número? ${FRASE}`);
    expect(texto(el.querySelector('[data-numero]'))).not.toMatch(PROIBIDO);
    fixture.destroy();
  });

  it('a lista de Conversas mostra "A IA sugere, a equipe acompanha" no número acompanhado, nunca "IA pausada neste número"', async () => {
    preparar();
    const fixture = TestBed.createComponent(ConversasPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    const conversa: ConversaAtendimento = {
      conversa_id: 1,
      numero_id: 7,
      numero_apelido: 'Recepção',
      jid: '5500000000001@s.whatsapp.net',
      nome: 'Paciente 1',
      estado: 'ia',
      ultimo_cliente_em: null,
      ultimo_humano_em: null,
      ultima_mensagem_em: '2026-11-30T10:00:00',
      aguardando_humano_desde: null,
      bloqueado: false,
      ia_desligada: false,
      ultima_mensagem: 'oi',
    };
    for (const r of http.match((r) => r.url === '/api/atendimento/conversas')) r.flush([conversa]);
    for (const r of http.match('/api/numeros')) r.flush([NUMERO]);
    for (const r of http.match('/api/cliente/painel')) r.flush(PAINEL);
    await estabilizar(fixture);
    const el = fixture.nativeElement as HTMLElement;
    const selos = Array.from(el.querySelectorAll('[data-conversa]')).map((c) => texto(c.querySelector('[data-situacao]')));
    expect(selos).toEqual([ROTULO_IA_ACOMPANHADA]);
    expect(selos.join(' ')).not.toMatch(PROIBIDO);
    fixture.destroy();
  });
});
