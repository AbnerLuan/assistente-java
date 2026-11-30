import { HttpClient } from '@angular/common/http';
import { Injectable, inject, signal } from '@angular/core';
import { mensagemErro } from '../shared/erro';

// Spec O, O4 (CAO4.1): a fila única "Esperando a equipe (todos os clientes)". Só contagens e nomes de contato: nunca o texto de uma mensagem, o telefone nem o identificador do WhatsApp.
export interface ClienteComFila {
  cliente_id: number;
  nome: string;
  total: number;
}

export interface ConversaEsperando {
  cliente_id: number;
  cliente_nome: string;
  conversa_id: number;
  numero_id: number;
  numero_apelido: string;
  // O nome do contato (null: ele não tem nome na conversa)
  nome: string | null;
  desde: string;
}

export interface FilaGeral {
  total: number;
  clientes: ClienteComFila[];
  conversas: ConversaEsperando[];
  // Em quantos clientes a leitura falhou (a fila mostra o que conseguiu ler e avisa)
  clientes_com_falha: number;
}

// A fila se atualiza neste intervalo enquanto a tela está aberta (a de um cliente só se atualiza a cada 30 s no menu)
export const INTERVALO_ESPERANDO_GERAL_MS = 30_000;

@Injectable({ providedIn: 'root' })
export class EsperandoGeralService {
  private readonly http = inject(HttpClient);

  readonly fila = signal<FilaGeral | null>(null);
  readonly carregando = signal(false);
  readonly erro = signal<string | null>(null);
  readonly atualizadoEm = signal<Date | null>(null);
  readonly falhaDesde = signal<Date | null>(null);

  // Só a resposta da carga mais recente vale
  private carga = 0;

  // silencioso: a atualização periódica não mostra "Carregando" nem troca a fila por um erro
  carregar(silencioso = false): void {
    const carga = ++this.carga;
    if (!silencioso) {
      this.carregando.set(true);
      this.erro.set(null);
    }
    this.http.get<FilaGeral>('/api/equipe/esperando').subscribe({
      next: (fila) => {
        if (carga !== this.carga) return;
        this.fila.set(fila);
        this.erro.set(null);
        this.carregando.set(false);
        this.atualizadoEm.set(new Date());
        this.falhaDesde.set(null);
      },
      error: (e: unknown) => {
        if (carga !== this.carga) return;
        this.carregando.set(false);
        if (!silencioso || !this.fila()) {
          this.erro.set(mensagemErro(e, 'Não foi possível carregar a fila de todos os clientes.'));
        } else if (!this.falhaDesde()) {
          this.falhaDesde.set(new Date());
        }
      },
    });
  }
}
