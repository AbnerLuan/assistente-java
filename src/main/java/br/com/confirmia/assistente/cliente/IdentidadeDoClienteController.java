package br.com.confirmia.assistente.cliente;

import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoComPainelDoCliente;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;

/**
 * {@code GET/PUT /api/cliente/identidade} e {@code GET /api/cliente/identidade/logo} (spec P, P3, D15): o nome de exibição e o logo do cliente, e o tema do painel (spec T: uma de três paletas prontas, só o responsável troca). As três são de qualquer usuário do
 * cliente (o PUT só do responsável, {@code 403 "responsavel"}) e só existem fora da instalação e com a chave do painel do cliente ligada (senão, 404 antes da permissão).
 */
@RestController
@NoPerfilAtendimento
class IdentidadeDoClienteController {

	private static final Set<String> CAMPOS = Set.of("nome_exibicao", "logo_base64", "tema");

	private final IdentidadeDoCliente identidade;
	private final PainelDoCliente painel;

	IdentidadeDoClienteController(IdentidadeDoCliente identidade, PainelDoCliente painel) {
		this.identidade = identidade;
		this.painel = painel;
	}

	@GetMapping("/api/cliente/identidade")
	@SoNoAtendimento
	@SoComPainelDoCliente(foraDaInstalacao = true)
	@ExigePermissao(funcao = CatalogoDePermissoes.LIVRE)
	IdentidadeDoCliente.Identidade ler() {
		semPainel();
		return identidade.identidade();
	}

	@PutMapping("/api/cliente/identidade")
	@SoNoAtendimento
	@SoComPainelDoCliente(foraDaInstalacao = true)
	@ExigePermissao(funcao = CatalogoDePermissoes.LIVRE)
	@ComCorpoJson
	IdentidadeDoCliente.Identidade gravar(HttpServletRequest requisicao) {
		semPainel();
		// Cliente pendente (C2, D15): lê, mas não grava nada (a rota é livre no catálogo, então a recusa é daqui)
		if (requisicao.getAttribute(br.com.confirmia.assistente.base.cliente.FiltroDoCliente.ATRIBUTO_PENDENTE) != null) {
			throw new ErroHttp(403, "cliente_pendente");
		}
		identidade.exigirResponsavel((Sessao) requisicao.getAttribute(Sessao.ATRIBUTO));
		var erros = new Erros();
		var corpo = Pydantic.corpoJson(requisicao, erros);
		String nome = null;
		boolean trocarNome = true;
		boolean trocarLogo = false;
		byte[] logo = null;
		String tema = null;
		if (corpo != null) {
			var base = Pydantic.loc("body");
			var objeto = Pydantic.objeto(erros, base, corpo);
			if (objeto != null) {
				var no = objeto.get("nome_exibicao");
				var locNome = Pydantic.loc(base, "nome_exibicao");
				// Spec T, D9: o corpo que traz o tema e nenhum dos outros dois campos muda só a paleta; fora isso o nome segue obrigatório (contrato da P3)
				boolean soTema = objeto.has("tema") && no == null && !objeto.has("logo_base64");
				if (no == null && soTema) {
					trocarNome = false;
				}
				else if (no == null) {
					Pydantic.faltando(erros, locNome);
				}
				else if (!no.isNull()) {
					if (!no.isString()) {
						erros.adicionar(locNome, "Input should be a valid string");
					}
					else if (!Pydantic.surrogateSolto(erros, locNome, no)) {
						nome = IdentidadeDoCliente.nomeValido(erros, locNome, no.asString());
					}
				}
				var noLogo = objeto.get("logo_base64");
				var locLogo = Pydantic.loc(base, "logo_base64");
				if (noLogo != null) {
					trocarLogo = true;
					if (!noLogo.isNull()) {
						if (!noLogo.isString()) {
							erros.adicionar(locLogo, "Input should be a valid string");
							trocarLogo = false;
						}
						else {
							// 413 e 415 saem aqui, antes dos 422 dos outros campos: o corpo grande ou do tipo errado não vale nem ser comparado
							logo = IdentidadeDoCliente.logoValido(erros, locLogo, noLogo.asString());
						}
					}
				}
				var noTema = objeto.get("tema");
				if (noTema != null) {
					var locTema = Pydantic.loc(base, "tema");
					if (noTema.isString() && IdentidadeDoCliente.TEMAS.contains(noTema.asString())) {
						tema = noTema.asString();
					}
					else {
						erros.adicionar(locTema, "Input should be 'deu-retorno', 'deu-retorno-escuro' or 'otimiza'");
					}
				}
				Pydantic.extraProibido(erros, base, objeto, CAMPOS);
			}
		}
		erros.lancarSeHouver();
		return identidade.gravar(new IdentidadeDoCliente.Pedido(nome, trocarNome, trocarLogo, logo, tema));
	}

	@GetMapping("/api/cliente/identidade/logo")
	@SoNoAtendimento
	@SoComPainelDoCliente(foraDaInstalacao = true)
	@ExigePermissao(funcao = CatalogoDePermissoes.LIVRE)
	ResponseEntity<byte[]> logo(HttpServletRequest requisicao) {
		semPainel();
		var logo = identidade.logo().orElseThrow(() -> new ErroHttp(404, "Not Found"));
		String etag = IdentidadeDoCliente.etag(logo.sha256());
		// Resposta da sessão de um usuário: nunca num cache compartilhado; o navegador revalida pelo ETag
		var base = ResponseEntity.status(HttpStatus.OK).eTag(etag).cacheControl(CacheControl.noCache().cachePrivate())
				.header(HttpHeaders.VARY, HttpHeaders.AUTHORIZATION).header("X-Content-Type-Options", "nosniff");
		if (IdentidadeDoCliente.etagCasa(requisicao.getHeader(HttpHeaders.IF_NONE_MATCH), logo.sha256())) {
			return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(etag).cacheControl(CacheControl.noCache().cachePrivate())
					.header(HttpHeaders.VARY, HttpHeaders.AUTHORIZATION).header("X-Content-Type-Options", "nosniff").build();
		}
		return base.contentType(MediaType.parseMediaType(logo.tipo()))
				.header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"logo." + nullToSafe(ImagemDoLogo.extensao(logo.tipo())) + "\"").body(logo.bytes());
	}

	private static String nullToSafe(@Nullable String extensao) {
		return extensao == null ? "bin" : extensao;
	}

	/** Chave ligada, mas o pedido é da instalação ou de quem não tem painel de cliente: não existe. */
	private void semPainel() {
		if (!painel.modoCliente()) {
			throw new ErroHttp(404, "Not Found");
		}
	}
}
