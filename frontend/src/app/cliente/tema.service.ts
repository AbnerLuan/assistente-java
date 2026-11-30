import { DOCUMENT } from '@angular/common';
import { HttpClient } from '@angular/common/http';
import { Injectable, inject, signal } from '@angular/core';
import { Subscription } from 'rxjs';
import { IdentidadeService } from './identidade.service';

// Spec T: as três paletas prontas do painel do cliente. Não existe paleta livre; a lista é a mesma do servidor (e do CHECK do banco).
export type TemaDoPainel = 'deu-retorno' | 'deu-retorno-escuro' | 'otimiza';

export const TEMA_PADRAO: TemaDoPainel = 'deu-retorno';

export interface OpcaoDeTema {
  id: TemaDoPainel;
  rotulo: string;
  descricao: string;
}

export const OPCOES_DE_TEMA: readonly OpcaoDeTema[] = [
  { id: 'deu-retorno', rotulo: 'Deu Retorno', descricao: 'Claro, com as cores da marca' },
  {
    id: 'deu-retorno-escuro',
    rotulo: 'Deu Retorno escuro',
    descricao: 'As cores da marca no escuro',
  },
  // O id 'otimiza' está gravado e não muda; o cliente vê só "Verde" (W1, D5)
  { id: 'otimiza', rotulo: 'Verde', descricao: 'Outra opção de cores, em tons de verde' },
];

export function temaValido(valor: unknown): valor is TemaDoPainel {
  return OPCOES_DE_TEMA.some((o) => o.id === valor);
}

const ATRIBUTO = 'data-tema';
export const URL_DO_TEMA_DA_EQUIPE = '/api/equipe/tema';

// Spec T, D5 e D10: aplica o tema como atributo data-tema no <html>. Só o casco do cliente (ATENDIMENTO, depois do login) liga; o PESSOAL, o painel da operação, o login e o
// cadastro nunca têm o atributo e seguem como sempre. Abre em deu-retorno e troca para o tema do cliente quando a identidade carregar; se a leitura falhar, fica em deu-retorno.
@Injectable({ providedIn: 'root' })
export class TemaService {
  private readonly documento = inject(DOCUMENT);
  private readonly identidade = inject(IdentidadeService);
  private readonly http = inject(HttpClient);

  readonly tema = signal<TemaDoPainel | null>(null);
  // Verdadeiro quando o tema na tela é o que o servidor devolveu (e não o padrão da abertura ou o de uma leitura que falhou): só esse vale ser guardado
  readonly daIdentidade = signal(false);
  private leitura: Subscription | null = null;

  // O casco do cliente abriu: o padrão já, o tema do cliente assim que a identidade responder.
  iniciar(): void {
    this.leitura?.unsubscribe();
    if (this.tema() === null) this.aplicar(TEMA_PADRAO);
    this.daIdentidade.set(false);
    this.leitura = this.identidade.ler().subscribe({
      next: (i) => {
        this.aplicar(temaValido(i.tema) ? i.tema : TEMA_PADRAO);
        this.daIdentidade.set(true);
      },
      // Leitura que falha (o 401 de um acesso encerrado, por exemplo) mantém o tema que já está na tela
      error: () => {
        if (this.tema() === null) this.aplicar(TEMA_PADRAO);
      },
    });
  }

  // Spec T2: o casco da equipe (operação do ATENDIMENTO) usa a paleta da instalação, uma só para toda a equipe. O padrão já na abertura; só a sessão da equipe (master) lê o tema gravado
  // (a rota é dela), então os demais usuários da operação ficam em deu-retorno sem consultar. Chamado de novo (o /api/eu chegou depois) não pisca: mantém o que está na tela.
  iniciarDaEquipe(consulta: boolean): void {
    this.leitura?.unsubscribe();
    this.leitura = null;
    if (this.tema() === null) this.aplicar(TEMA_PADRAO);
    if (!consulta) return;
    this.leitura = this.http.get<{ tema: string }>(URL_DO_TEMA_DA_EQUIPE).subscribe({
      next: (r) => this.aplicar(temaValido(r?.tema) ? r.tema : TEMA_PADRAO),
      error: () => this.aplicar(TEMA_PADRAO),
    });
  }

  aplicar(tema: TemaDoPainel): void {
    this.documento.documentElement.setAttribute(ATRIBUTO, tema);
    this.tema.set(tema);
  }

  // Depois de salvar: troca na hora, mas só se o casco do cliente está aberto (fora dele o atributo nunca existe).
  aplicarSeAtivo(tema: TemaDoPainel): void {
    if (this.tema() !== null) this.aplicar(tema);
  }

  // Saiu do casco do cliente (sair, trocar de modo, ver as telas da equipe): o atributo some e vale o otz.
  limpar(): void {
    this.leitura?.unsubscribe();
    this.leitura = null;
    this.documento.documentElement.removeAttribute(ATRIBUTO);
    this.tema.set(null);
    this.daIdentidade.set(false);
  }
}
