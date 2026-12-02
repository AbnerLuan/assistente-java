import { DOCUMENT, Injectable, inject, signal } from '@angular/core';
import { Location } from '@angular/common';
import { mensagemErro } from '../shared/erro';
import { EquipeService } from './equipe.service';

// Spec Suporte, S3 (D8): o botão "Ver como" da lista e da ficha. Abre o acesso `ver` da F4 e leva o token para uma aba nova, no fragmento (#acesso=), que a aba lê e apaga do
// endereço. O token passa por aqui só como variável local: nunca vai para um signal, para o localStorage nem para a rota deste painel.
@Injectable({ providedIn: 'root' })
export class VerComoService {
  private readonly equipe = inject(EquipeService);
  private readonly documento = inject(DOCUMENT);
  private readonly local = inject(Location);

  // O cliente cujo acesso está sendo aberto (o botão fica desabilitado) e o erro da última tentativa
  readonly abrindo = signal<number | null>(null);
  readonly erro = signal<string | null>(null);

  // Spec K1, G4: com `destino`, a aba abre direto na tela pedida (a Configurar a IA ou, spec I3, a IA avançada); o servidor não participa, é só a primeira tela do painel do cliente.
  abrir(clienteId: number, destino?: 'configurar' | 'ia' | 'whatsapp' | 'agenda'): void {
    if (this.abrindo() !== null) return;
    this.erro.set(null);
    // A aba se abre já, dentro do clique (depois de uma chamada assíncrona o navegador a trataria como pop-up); o endereço vem com a resposta
    const aba = this.documento.defaultView?.open('about:blank', '_blank') ?? null;
    if (!aba) {
      // Sem aba não se abre acesso: nada é pedido ao servidor (e nada fica auditado sem uso)
      this.erro.set(
        'O navegador bloqueou a aba nova. Permita pop-ups deste endereço e tente de novo.',
      );
      return;
    }
    this.abrindo.set(clienteId);
    try {
      aba.opener = null;
    } catch {
      // Sem poder cortar o vínculo, segue: a aba é do mesmo endereço
    }
    this.equipe.abrirAcessoParaVer(clienteId).subscribe({
      next: (acesso) => {
        this.abrindo.set(null);
        aba.location.href =
          this.local.prepareExternalUrl('/acesso') +
          '#acesso=' +
          encodeURIComponent(acesso.token) +
          (destino ? '&ir=' + destino : '') +
          // Spec U5 lote 3, U6: o cliente do acesso vai junto (não é segredo): a tela de "Acesso encerrado" volta à ficha dele
          '&cliente=' +
          clienteId;
      },
      error: (e: unknown) => {
        this.abrindo.set(null);
        aba.close();
        this.erro.set(mensagemErro(e, 'Não foi possível abrir o acesso.'));
      },
    });
  }
}
