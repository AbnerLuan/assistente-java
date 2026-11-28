// O token dos links do e-mail vai no fragmento (#t=...): não chega ao servidor, ao log nem ao Referer. A tela o lê e o tira da barra de endereço antes de qualquer pedido.
export function lerTokenDoLink(documento: Document): string | null {
  const m = /[#&]t=([A-Za-z0-9_-]+)/.exec(documento.location.hash);
  const janela = documento.defaultView;
  janela?.history.replaceState(janela.history.state, '', documento.location.pathname + documento.location.search);
  return m ? m[1] : null;
}

// Spec C, C4 (D7): o retorno do Google redireciona para /admin/conta/google#c=<código de troca>. O código (uso único, 60 s) sai da barra de endereço na hora e vai por POST; nunca fica na query.
export function lerCodigoDoGoogle(documento: Document): string | null {
  const m = /[#&]c=([A-Za-z0-9_-]+)/.exec(documento.location.hash);
  const janela = documento.defaultView;
  janela?.history.replaceState(janela.history.state, '', documento.location.pathname + documento.location.search);
  return m ? m[1] : null;
}

// Spec C, C4: o retorno com falha redireciona para /admin/login#erro=google, sem detalhe. Lê e limpa o fragmento.
export function lerErroDoGoogle(documento: Document): boolean {
  const veio = /[#&]erro=google(?:&|$)/.test(documento.location.hash);
  if (veio) {
    const janela = documento.defaultView;
    janela?.history.replaceState(janela.history.state, '', documento.location.pathname + documento.location.search);
  }
  return veio;
}
