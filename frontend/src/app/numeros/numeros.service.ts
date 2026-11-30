import { Injectable, inject, signal } from '@angular/core';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  ConexaoDoNumero,
  MotivoNumero,
  Numero,
  NumeroCriado,
  NumeroNovo,
  RespostaQr,
  SituacaoNumero,
  StatusNumero,
} from '../core/api';
import { mensagemErro } from '../shared/erro';

const BASE = '/api/numeros';

export const ROTULO_STATUS: Record<StatusNumero, string> = {
  conectado: 'Conectado',
  conectando: 'Conectando',
  desconectado: 'Desconectado',
  desconhecido: 'Sem verificação ainda',
};

// U5 lote 2: o estado do WhatsApp que a pessoa vê vem do servidor (`conexao`); só um servidor antigo, sem o campo, cai no `status`.
// O servidor atual sempre manda `conexao`; sem ele (servidor antigo) o `status` vale, e um valor fora do contrato fica "desconhecido".
export function conexaoDoNumero(n: Pick<Numero, 'status' | 'conexao'>): ConexaoDoNumero | 'desconhecido' {
  if (n.conexao) return n.conexao;
  return n.status === 'conectado' || n.status === 'conectando' || n.status === 'desconectado' ? n.status : 'desconhecido';
}

export const ROTULO_CONEXAO: Record<ConexaoDoNumero, string> = {
  conectado: 'Conectado',
  conectando: 'Conectando',
  desconectado: 'Desconectado',
};

// O texto da etiqueta: o do `conexao`; sem ele, o do `status` (inclusive o valor fora do contrato, cru)
export function rotuloDaConexao(n: Pick<Numero, 'status' | 'conexao'>): string {
  if (n.conexao) return ROTULO_CONEXAO[n.conexao];
  return Object.hasOwn(ROTULO_STATUS, n.status) ? ROTULO_STATUS[n.status] : n.status;
}

// Spec 35: o que está acontecendo e o que fazer, por motivo. O horário só entra com a próxima tentativa.
export function dicaDoMotivo(n: Pick<Numero, 'motivo' | 'proxima_tentativa'>): string | null {
  const motivo: MotivoNumero | null | undefined = n.motivo;
  if (motivo === 'sessao_encerrada') return 'Sessão encerrada no celular: leia o QR de novo';
  if (motivo === 'conflito') return 'Conflito de sessão: o servidor vai reiniciar a conexão';
  if (motivo === 'reconectando') {
    const proxima = n.proxima_tentativa ? new Date(n.proxima_tentativa) : null;
    if (proxima && !Number.isNaN(proxima.getTime())) {
      const hora = proxima.toLocaleTimeString('pt-BR', { hour: '2-digit', minute: '2-digit' });
      return `Conexão caiu: reconectando sozinho (próxima tentativa às ${hora})`;
    }
    return 'Conexão caiu: reconectando sozinho';
  }
  return null;
}

// As rotas que falam com a Evolution respondem 502 {"ok": false, "erro": "<código>"}.
const ERROS_DA_EVOLUTION: Record<string, string> = {
  evolution_licenca: 'O serviço de conexão com o WhatsApp está sem licença ativa. Fale com o suporte.',
  evolution_indisponivel:
    'O serviço de conexão com o WhatsApp não respondeu. Tente de novo em instantes.',
  instancia_inexistente_na_evolution:
    'Esta conexão não existe mais no serviço de WhatsApp. Exclua o número aqui ou crie a conexão de novo.',
};

export function mensagemNumeros(erro: unknown, padrao: string): string {
  if (erro instanceof HttpErrorResponse && erro.status === 502) {
    const codigo =
      erro.error && typeof erro.error === 'object' ? (erro.error as { erro?: unknown }).erro : null;
    // hasOwn: o código vem do servidor e não pode casar com __proto__, toString etc.
    if (typeof codigo === 'string' && Object.hasOwn(ERROS_DA_EVOLUTION, codigo)) {
      return ERROS_DA_EVOLUTION[codigo];
    }
  }
  return mensagemErro(erro, padrao);
}

// Spec P1: o que o servidor responde ao "Desistir deste número" (o detail é um código), em português para a tela
const RECUSAS_DA_DESISTENCIA: Record<string, string> = {
  numero_principal: 'O número principal não pode ser apagado.',
  numero_ja_conectou: 'Este número já foi conectado alguma vez, então só a nossa equipe pode apagá-lo. Fale com a gente.',
  numero_com_conversas: 'Este número já tem conversas, então só a nossa equipe pode apagá-lo. Fale com a gente.',
  responsavel: 'Só o responsável pela conta pode desistir de um número.',
  somente_leitura: 'Você está só olhando esta conta: não dá para apagar o número.',
  cliente_pendente: 'A conta ainda não foi liberada.',
};

export function mensagemDaDesistencia(erro: unknown): string {
  if (erro instanceof HttpErrorResponse) {
    const detalhe = erro.error && typeof erro.error === 'object' ? (erro.error as { detail?: unknown }).detail : null;
    if (typeof detalhe === 'string' && Object.hasOwn(RECUSAS_DA_DESISTENCIA, detalhe)) return RECUSAS_DA_DESISTENCIA[detalhe];
    if (erro.status === 404) return 'Este número não existe mais.';
  }
  return mensagemNumeros(erro, 'Não foi possível desistir do número. Tente de novo.');
}

@Injectable({ providedIn: 'root' })
export class NumerosService {
  private readonly http = inject(HttpClient);

  readonly lista = signal<Numero[]>([]);
  readonly carregando = signal(false);
  readonly erro = signal<string | null>(null);
  // Spec 37, D2: quando a lista foi atualizada pela última vez e, se a atualização automática falhou com
  // a lista na tela, desde quando está sem conexão.
  readonly atualizadoEm = signal<Date | null>(null);
  readonly falhaDesde = signal<Date | null>(null);

  // Só a resposta da carga mais recente vale: a do polling pode chegar depois de uma ação.
  private carga = 0;

  // silencioso: a atualização do polling não mostra "Carregando" nem troca a lista por um erro.
  carregar(silencioso = false): void {
    const carga = ++this.carga;
    if (!silencioso) {
      this.carregando.set(true);
      this.erro.set(null);
    }
    this.http.get<Numero[]>(BASE).subscribe({
      next: (numeros) => {
        if (carga !== this.carga) return;
        this.lista.set(numeros);
        this.atualizadoEm.set(new Date());
        this.falhaDesde.set(null);
        this.erro.set(null);
        this.carregando.set(false);
      },
      error: (e: unknown) => {
        if (carga !== this.carga) return;
        this.carregando.set(false);
        if (!silencioso || !this.lista().length) {
          this.erro.set(mensagemErro(e, 'Não foi possível carregar os números.'));
        } else if (!this.falhaDesde()) {
          this.falhaDesde.set(new Date());
        }
      },
    });
  }

  conectarNovo(entrada: NumeroNovo): Observable<NumeroCriado> {
    return this.http.post<NumeroCriado>(`${BASE}/conectar-novo`, entrada);
  }

  qr(id: number): Observable<RespostaQr> {
    return this.http.get<RespostaQr>(`${BASE}/${id}/qr`);
  }

  situacao(id: number): Observable<SituacaoNumero> {
    return this.http.get<SituacaoNumero>(`${BASE}/${id}/status`);
  }

  reconectar(id: number): Observable<RespostaQr> {
    return this.http.post<RespostaQr>(`${BASE}/${id}/reconectar`, {});
  }

  desconectar(id: number): Observable<Numero> {
    return this.http.post<Numero>(`${BASE}/${id}/desconectar`, {});
  }

  alterarAtivo(id: number, ativo: boolean): Observable<Numero> {
    return this.http.patch<Numero>(`${BASE}/${id}`, { ativo });
  }

  excluir(id: number): Observable<unknown> {
    return this.http.delete(`${BASE}/${id}`);
  }

  // Spec P1: o responsável do cliente desiste de um número que nunca conectou (o servidor decide; a rota é a do painel do cliente)
  desistir(id: number): Observable<unknown> {
    return this.http.delete(`/api/cliente/numeros/${id}`);
  }
}
