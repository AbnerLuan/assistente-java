import { Injector, inject } from '@angular/core';
import { PerfilInstalacao } from '../../core/api';
import { StatusService, perfilDoStatus } from '../../core/status.service';
import { EntradaAjuda } from './textos';

// O perfil da instalação para a ajuda, lido só quando a entrada depende dele: a maioria das ajudas
// vale nos dois perfis e não precisa do /api/status (nem do HttpClient).
export function lerPerfilDaAjuda(): () => PerfilInstalacao | null {
  const injector = inject(Injector);
  let status: StatusService | null | undefined;
  return () => {
    if (status === undefined) {
      try {
        status = injector.get(StatusService);
      } catch {
        status = null;
      }
    }
    return status ? perfilDoStatus(status.status()) : null;
  };
}

// Spec 10: a ajuda de um perfil não aparece no outro, nem enquanto o perfil não chegou.
export function visivelNoPerfil(entrada: EntradaAjuda | null, perfil: () => PerfilInstalacao | null): boolean {
  if (!entrada) return false;
  return !entrada.perfil || entrada.perfil === perfil();
}
