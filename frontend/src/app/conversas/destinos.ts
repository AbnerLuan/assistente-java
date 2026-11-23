import { Observable, catchError, forkJoin, map, of } from 'rxjs';
import { AgentesService } from '../agentes/agentes.service';
import { ServicosService } from '../servicos/servicos.service';

export interface OpcaoDestino {
  id: number;
  nome: string;
  ativo: boolean;
}

export type DestinosPorTipo = Record<string, OpcaoDestino[]>;

// Chaves iguais às de roteamento.DESTINOS no backend (e a /api/opcoes.tipos_destino).
const ROTULOS: Record<string, string> = { AGENTE: 'Agente', SERVICO: 'Serviço', MODULO: 'Módulo' };

export function rotuloTipoDestino(tipo: string | null | undefined): string {
  if (!tipo) return '';
  // hasOwn: o tipo vem do servidor e não pode casar com constructor, toString etc. do protótipo.
  return Object.hasOwn(ROTULOS, tipo) ? ROTULOS[tipo] : tipo;
}

// Candidatos a destino de cada tipo conhecido. Uma lista que falha vira vazia e o erro sobe
// só se as duas falharem, para o usuário ainda conseguir escolher do tipo que carregou.
export function carregarDestinos(
  agentes: AgentesService,
  servicos: ServicosService,
): Observable<DestinosPorTipo> {
  let falhas = 0;
  const seguro = <T>(fonte: Observable<T[]>) =>
    fonte.pipe(
      catchError((e: unknown) => {
        falhas++;
        if (falhas === 2) throw e;
        return of([] as T[]);
      }),
    );
  return forkJoin({
    AGENTE: seguro(agentes.listar()),
    SERVICO: seguro(servicos.listar()),
  }).pipe(
    map(({ AGENTE, SERVICO }) => ({
      AGENTE: AGENTE.map((a) => ({ id: a.id, nome: a.nome, ativo: a.ativo })),
      SERVICO: SERVICO.map((s) => ({ id: s.id, nome: s.nome, ativo: s.ativo })),
    })),
  );
}
