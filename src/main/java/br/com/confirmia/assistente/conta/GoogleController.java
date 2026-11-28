package br.com.confirmia.assistente.conta;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.provisionamento.EntradaComGoogle;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.google.ClienteDoGoogle;
import br.com.confirmia.assistente.base.google.ConfigDoGoogle;
import br.com.confirmia.assistente.base.google.CookieDoGoogle;
import br.com.confirmia.assistente.base.google.FalhaNoGoogle;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.SemSessao;
import br.com.confirmia.assistente.base.seguranca.ServicoDeToken;
import br.com.confirmia.assistente.base.seguranca.SoComGoogleAtivo;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;

/**
 * Entrar com Google (spec C, C4, D7): o fluxo de código do OpenID Connect no servidor, com PKCE (S256), {@code state} e {@code nonce}. Tudo atrás de
 * {@code assistente.conta.google.ativo} (desligada: as três rotas dão {@code 404}) e do client id e segredo do Google.
 * <ol>
 * <li>{@code GET /api/conta/google/inicio}: gera {@code state}, {@code nonce} e o verificador PKCE, prende os três ao navegador no cookie {@code __Host-dr_oauth} e vai ao Google ({@code 302}).
 * <li>{@code GET /api/conta/google/retorno}: confere o cookie e o {@code state} (uso único no banco), troca o {@code code}, confere o {@code id_token} e redireciona para
 * {@code /admin/conta/google#c=<código de troca>}. Qualquer falha: {@code /admin/login#erro=google}, sem detalhe. O token de sessão nunca vai em URL.
 * <li>{@code POST /api/conta/google/trocar}: o código de uso único (60 s) vira a sessão, ou {@code 409 aceite_pendente} para o usuário novo, que aceita os termos e repete.
 * </ol>
 * Nada de {@code code}, {@code state}, token ou segredo vai para log.
 */
@RestController
@NoPerfilAtendimento
class GoogleController {

	private static final Logger LOG = LoggerFactory.getLogger("assistente");
	private static final String ERRO = "/admin/login#erro=google";
	private static final String TELA_DA_TROCA = "/admin/conta/google#c=";

	private final ConfigDoGoogle config;
	private final CookieDoGoogle cookie;
	private final ClienteDoGoogle cliente;
	private final EntradaComGoogle entrada;
	private final ServicoDeToken token;

	GoogleController(ConfigDoGoogle config, CookieDoGoogle cookie, ClienteDoGoogle cliente, EntradaComGoogle entrada, ServicoDeToken token) {
		this.config = config;
		this.cookie = cookie;
		this.cliente = cliente;
		this.entrada = entrada;
		this.token = token;
	}

	@GetMapping("/api/conta/google/inicio")
	@SoNoAtendimento
	@SoComGoogleAtivo
	@SemSessao
	ResponseEntity<Void> inicio() {
		exigirDisponivel();
		var fluxo = cookie.novo();
		return ResponseEntity.status(HttpStatus.FOUND).header(HttpHeaders.LOCATION, config.urlDeAutorizacao(fluxo.state(), fluxo.nonce(), fluxo.desafio()))
				.header(HttpHeaders.SET_COOKIE, cookie.cabecalho(fluxo)).header(HttpHeaders.CACHE_CONTROL, "no-store").build();
	}

	@GetMapping("/api/conta/google/retorno")
	@SoNoAtendimento
	@SoComGoogleAtivo
	@SemSessao
	ResponseEntity<?> retorno(HttpServletRequest requisicao, @RequestParam(name = "code", required = false) @Nullable String code,
			@RequestParam(name = "state", required = false) @Nullable String state,
			@CookieValue(name = CookieDoGoogle.NOME, required = false) @Nullable String doCookie) {
		exigirDisponivel();
		try {
			// O limite antes de tudo (D16); numa navegação o estouro também volta ao login, sem JSON
			entrada.limiteDoRetorno(requisicao.getRemoteAddr());
			var fluxo = cookie.ler(doCookie).orElseThrow(() -> new FalhaNoGoogle("cookie do fluxo ausente, inválido ou vencido"));
			if (state == null || code == null || code.isBlank() || !iguais(state, fluxo.state())) {
				throw new FalhaNoGoogle("state ou code ausente ou diferente do cookie");
			}
			if (!entrada.usarState(state, fluxo.expiraEm())) {
				throw new FalhaNoGoogle("state já usado");
			}
			var identidade = cliente.identificar(code, fluxo);
			var guardado = entrada.guardar(identidade);
			// O código só vale no navegador que fez o retorno: o vínculo vai num cookie de 60 s (quem recebe só o link #c= não o tem)
			return redirecionar(TELA_DA_TROCA + guardado.codigo())
					.headers(h -> h.add(HttpHeaders.SET_COOKIE, CookieDoGoogle.cabecalhoDaTroca(guardado.vinculo(), 60))).build();
		}
		catch (FalhaNoGoogle falha) {
			// O motivo em palavras vai para o log; o navegador só recebe o erro genérico
			LOG.warn("Entrada com Google recusada: {}", falha.getMessage());
			return redirecionar(ERRO).build();
		}
		catch (RuntimeException falha) {
			// Limite de taxa (429), banco fora, qualquer outra: numa navegação nunca se responde JSON, só o erro genérico (a mensagem pode trazer dados: só o tipo vai ao log)
			LOG.warn("Entrada com Google recusada no retorno ({})", falha.getClass().getSimpleName());
			return redirecionar(ERRO).build();
		}
	}

	@PostMapping("/api/conta/google/trocar")
	@SoNoAtendimento
	@SoComGoogleAtivo
	@SemSessao
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> trocar(HttpServletRequest requisicao,
			@CookieValue(name = CookieDoGoogle.NOME_DA_TROCA, required = false) @Nullable String vinculo) {
		exigirDisponivel();
		var erros = new Erros();
		JsonNode corpoJson = Pydantic.corpoJson(requisicao, erros);
		var corpo = corpoJson == null ? null : ModelosDaConta.lerTrocaDoGoogle(corpoJson, erros);
		erros.lancarSeHouver();
		var troca = Objects.requireNonNull(corpo);
		var resultado = entrada.trocar(troca.codigo(), vinculo, troca.aceites(), requisicao.getRemoteAddr(), requisicao.getHeader("User-Agent"));
		if (resultado instanceof EntradaComGoogle.AceitePendente pendente) {
			var saida = new LinkedHashMap<String, Object>();
			saida.put("detail", "aceite_pendente");
			saida.put("documentos", pendente.documentos().stream().map(d -> {
				var item = new LinkedHashMap<String, Object>();
				item.put("documento", d.codigo());
				item.put("titulo", d.titulo());
				item.put("versao", d.versao());
				return (Map<String, Object>) item;
			}).toList());
			// O usuário novo precisa ler e aceitar os termos: só este código passa a valer 10 min, e o cookie de vínculo acompanha
			var resposta = ResponseEntity.status(HttpStatus.CONFLICT).header(HttpHeaders.CACHE_CONTROL, "no-store");
			if (vinculo != null) {
				resposta = resposta.header(HttpHeaders.SET_COOKIE,
						CookieDoGoogle.cabecalhoDaTroca(vinculo, EntradaComGoogle.VIDA_DO_CODIGO_DO_USUARIO_NOVO.toSeconds()));
			}
			return resposta.contentType(MediaType.APPLICATION_JSON).body(saida);
		}
		var sessao = (EntradaComGoogle.Sessao) resultado;
		var emitida = token.emitir("u:" + sessao.usuarioId(), sessao.versaoSessao(), null);
		var saida = new LinkedHashMap<String, Object>();
		saida.put("token", emitida.token());
		saida.put("expira_em", emitida.expiraEm());
		return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store").header(HttpHeaders.SET_COOKIE, CookieDoGoogle.apagarTroca())
				.contentType(MediaType.APPLICATION_JSON).body(saida);
	}

	/** Ligada sem client id ou segredo: a função não existe (a mesma resposta da chave desligada). */
	private void exigirDisponivel() {
		if (!config.disponivel()) {
			throw new ErroHttp(404, "Not Found");
		}
	}

	private static boolean iguais(String a, String b) {
		return java.security.MessageDigest.isEqual(a.getBytes(java.nio.charset.StandardCharsets.UTF_8), b.getBytes(java.nio.charset.StandardCharsets.UTF_8));
	}

	/** O redirecionamento do retorno: sempre apaga o cookie (uso único no navegador) e nada fica em cache. */
	private static ResponseEntity.BodyBuilder redirecionar(String destino) {
		return ResponseEntity.status(HttpStatus.FOUND).header(HttpHeaders.LOCATION, destino).header(HttpHeaders.SET_COOKIE, CookieDoGoogle.apagar())
				.header(HttpHeaders.CACHE_CONTROL, "no-store").header("Referrer-Policy", "no-referrer");
	}
}
