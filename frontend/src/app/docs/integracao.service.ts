import { DestroyRef, Injectable, inject, signal } from '@angular/core';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ResultadoTesteGateway, ResultadoTesteIntegracao, SituacaoIntegracao } from '../core/api';
import { mensagemErro } from '../shared/erro';

// O mesmo prazo de endpoint.PRAZO_TESTE_S, no backend: o teste não espera os 5 minutos do contrato
export const PRAZO_TESTE_INTEGRACAO_S = 30;

// Spec 32: o mapa dos erros do pedido mora em atendimento/rotulos-pedido.ts (a Saúde também o lê)
export { ROTULO_ERRO_PEDIDO } from '../atendimento/rotulos-pedido';

// Spec 28: por que um retorno do gateway foi descartado (nada dele chega ao cliente).
export const ROTULO_DESCARTE: Record<string, string> = {
  corpo_grande: 'Corpo grande demais',
  json_invalido: 'Corpo que não é JSON com payload',
  cifra_invalida: 'Payload que não decifra',
  sem_id_pedido: 'Sem idPedido',
  pedido_desconhecido: 'Pedido desconhecido, já concluído ou vencido',
  repetido: 'Retorno repetido',
  mensagem_id_diferente: 'mensagemId diferente do recibo',
  destino_divergente: 'Conversa ou números diferentes dos do pedido',
};

// Spec 28: cada etapa do teste no gateway é um objeto com `ok` booleano (o retorno, com a situação).
function etapasValidas(etapas: unknown): etapas is ResultadoTesteGateway['etapas'] {
  if (!etapas || typeof etapas !== 'object' || Array.isArray(etapas)) return false;
  const e = etapas as Record<string, unknown>;
  const objeto = (v: unknown): v is Record<string, unknown> => !!v && typeof v === 'object' && !Array.isArray(v);
  return (
    objeto(e['autenticacao']) &&
    typeof e['autenticacao']['ok'] === 'boolean' &&
    objeto(e['envio']) &&
    typeof e['envio']['ok'] === 'boolean' &&
    objeto(e['retorno']) &&
    typeof e['retorno']['situacao'] === 'string'
  );
}

// Com responseType 'text' o corpo do erro chega como string; o {"detail": ...} precisa ser lido.
export function erroDeTexto(e: unknown, padrao: string): string {
  if (e instanceof HttpErrorResponse && typeof e.error === 'string') {
    let corpo: unknown = null;
    try {
      corpo = JSON.parse(e.error);
    } catch {
      // corpo não é JSON: fica a mensagem padrão com o status
    }
    e = new HttpErrorResponse({ error: corpo, status: e.status, statusText: e.statusText });
  }
  return mensagemErro(e, padrao);
}

// Spec 17: a aba Integração da Documentação. Provido pela tela: o estado vive enquanto ela está aberta.
@Injectable()
export class IntegracaoService {
  private readonly http = inject(HttpClient);
  // O da tela que provê o serviço: as leituras param ao sair dela; o teste (POST) não.
  private readonly destroyRef = inject(DestroyRef);

  readonly situacao = signal<SituacaoIntegracao | null>(null);
  readonly carregandoSituacao = signal(false);
  readonly erroSituacao = signal<string | null>(null);

  readonly contrato = signal('');
  readonly carregandoContrato = signal(false);
  readonly erroContrato = signal<string | null>(null);

  readonly testando = signal(false);
  readonly resultado = signal<ResultadoTesteIntegracao | null>(null);
  // Spec 28: o resultado no modo gateway, em etapas
  readonly resultadoGateway = signal<ResultadoTesteGateway | null>(null);
  readonly erroTeste = signal<string | null>(null);

  carregar(): void {
    this.carregarSituacao();
    this.carregarContrato();
  }

  carregarSituacao(): void {
    this.carregandoSituacao.set(true);
    this.erroSituacao.set(null);
    this.http
      .get<SituacaoIntegracao>('/api/atendimento/integracao')
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (s) => {
          if (s && typeof s === 'object' && !Array.isArray(s)) {
            this.situacao.set({ ...s, erros: Array.isArray(s.erros) ? s.erros : [] });
          } else {
            this.erroSituacao.set('Resposta inesperada do servidor ao ler a configuração da integração.');
          }
          this.carregandoSituacao.set(false);
        },
        error: (e: unknown) => {
          this.erroSituacao.set(mensagemErro(e, 'Não foi possível carregar a configuração da integração.'));
          this.carregandoSituacao.set(false);
        },
      });
  }

  carregarContrato(): void {
    this.carregandoContrato.set(true);
    this.erroContrato.set(null);
    this.http
      .get('/api/docs/integracao', { responseType: 'text' })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (texto) => {
          this.contrato.set(texto);
          this.carregandoContrato.set(false);
        },
        error: (e: unknown) => {
          this.erroContrato.set(erroDeTexto(e, 'Não foi possível carregar o contrato'));
          this.carregandoContrato.set(false);
        },
      });
  }

  testar(): void {
    if (this.testando()) return;
    this.testando.set(true);
    this.resultado.set(null);
    this.resultadoGateway.set(null);
    this.erroTeste.set(null);
    this.http.post<ResultadoTesteIntegracao | ResultadoTesteGateway>('/api/atendimento/integracao/testar', {}).subscribe({
      next: (r) => {
        if (!r || typeof r !== 'object' || Array.isArray(r)) {
          this.erroTeste.set('Resposta inesperada do servidor ao testar a integração.');
        } else if ('etapas' in r) {
          // Spec 28: o template lê as três etapas; faltando alguma, é resposta fora do esperado
          if (etapasValidas(r.etapas)) this.resultadoGateway.set(r);
          else this.erroTeste.set('Resposta inesperada do servidor ao testar a integração.');
        } else {
          this.resultado.set(r as ResultadoTesteIntegracao);
        }
        this.testando.set(false);
      },
      error: (e: unknown) => {
        this.erroTeste.set(mensagemErro(e, 'Não foi possível testar a integração.'));
        this.testando.set(false);
      },
    });
  }
}
