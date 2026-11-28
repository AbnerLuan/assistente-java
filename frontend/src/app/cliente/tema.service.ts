import { DOCUMENT } from '@angular/common';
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
  { id: 'otimiza', rotulo: 'Otimiza', descricao: 'Verde, o visual de antes' },
];

export function temaValido(valor: unknown): valor is TemaDoPainel {
  return OPCOES_DE_TEMA.some((o) => o.id === valor);
}

const ATRIBUTO = 'data-tema';

// Spec T, D5 e D10: aplica o tema como atributo data-tema no <html>. Só o casco do cliente (ATENDIMENTO, depois do login) liga; o PESSOAL, o painel da operação, o login e o
// cadastro nunca têm o atributo e seguem como sempre. Abre em deu-retorno e troca para o tema do cliente quando a identidade carregar; se a leitura falhar, fica em deu-retorno.
@Injectable({ providedIn: 'root' })
export class TemaService {
  private readonly documento = inject(DOCUMENT);
  private readonly identidade = inject(IdentidadeService);

  readonly tema = signal<TemaDoPainel | null>(null);
  private leitura: Subscription | null = null;

  // O casco do cliente abriu: o padrão já, o tema do cliente assim que a identidade responder.
  iniciar(): void {
    this.leitura?.unsubscribe();
    if (this.tema() === null) this.aplicar(TEMA_PADRAO);
    this.leitura = this.identidade.ler().subscribe({
      next: (i) => this.aplicar(temaValido(i.tema) ? i.tema : TEMA_PADRAO),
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
  }
}
