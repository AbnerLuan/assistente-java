import { Injectable, signal } from '@angular/core';
import { EmpresaPublica } from './api';

// Spec CN, CN2: a identificação da empresa (razão social, CNPJ, endereço e e-mail de contato) vem do servidor, a fonte única
// (GET /api/conta/config, bloco empresa, público). O MarcaService entrega a resposta ao abrir o app; sem ela (PESSOAL, falha ou bloco
// malformado), nada de identificação aparece: nunca um texto fixo que divirja do servidor.
@Injectable({ providedIn: 'root' })
export class EmpresaService {
  readonly dados = signal<EmpresaPublica | null>(null);

  definir(bruto: unknown): void {
    this.dados.set(lerEmpresa(bruto));
  }
}

function lerEmpresa(bruto: unknown): EmpresaPublica | null {
  if (!bruto || typeof bruto !== 'object') return null;
  const b = bruto as Record<string, unknown>;
  const campos = ['razao_social', 'cnpj', 'endereco', 'email'] as const;
  if (!campos.every((c) => typeof b[c] === 'string' && (b[c] as string).trim() !== '')) return null;
  return {
    razao_social: (b['razao_social'] as string).trim(),
    cnpj: (b['cnpj'] as string).trim(),
    endereco: (b['endereco'] as string).trim(),
    email: (b['email'] as string).trim(),
  };
}
