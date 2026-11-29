import { Injectable, inject, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { catchError, of } from 'rxjs';

// Spec P, P3 (D13): a Ajuda não tem backend. O conteúdo (os textos e os vídeos são da Ju) vem de um arquivo empacotado com o front, frontend/public/ajuda/cliente.json.
export interface TopicoDeAjuda {
  id: string;
  titulo: string;
  texto: string;
  // Link do vídeo não listado; só https. Abre em nova aba (nenhum iframe de terceiro no painel).
  video: string | null;
}

// Relativo de propósito (U1, D4): o app é servido sob /admin/ e o navegador resolve o caminho pelo <base href>; com a barra na frente o pedido ia para a raiz e dava 404.
export const URL_DA_AJUDA = 'ajuda/cliente.json';

// O arquivo é conteúdo editável por gente: só passa o que tem a forma esperada, e o link do vídeo só se for https.
export function topicosValidos(corpo: unknown): TopicoDeAjuda[] {
  const lista = (corpo as { topicos?: unknown } | null)?.topicos;
  if (!Array.isArray(lista)) return [];
  const saida: TopicoDeAjuda[] = [];
  for (const item of lista) {
    const t = item as Partial<Record<keyof TopicoDeAjuda, unknown>> | null;
    if (
      !t ||
      typeof t !== 'object' ||
      typeof t.titulo !== 'string' ||
      typeof t.texto !== 'string' ||
      !t.titulo.trim()
    )
      continue;
    const video =
      typeof t.video === 'string' && /^https:\/\/[^\s]+$/i.test(t.video.trim())
        ? t.video.trim()
        : null;
    saida.push({
      id: typeof t.id === 'string' && t.id ? t.id : `topico-${saida.length + 1}`,
      titulo: t.titulo,
      texto: t.texto,
      video,
    });
  }
  return saida;
}

@Injectable({ providedIn: 'root' })
export class AjudaService {
  private readonly http = inject(HttpClient);
  readonly topicos = signal<TopicoDeAjuda[]>([]);
  readonly carregado = signal(false);

  carregar(): void {
    this.http
      .get<unknown>(URL_DA_AJUDA)
      .pipe(catchError(() => of(null)))
      .subscribe((corpo) => {
        this.topicos.set(topicosValidos(corpo));
        this.carregado.set(true);
      });
  }
}
