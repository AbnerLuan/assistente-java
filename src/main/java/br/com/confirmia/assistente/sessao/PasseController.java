package br.com.confirmia.assistente.sessao;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.erro.ErroDeCampo;
import br.com.confirmia.assistente.base.erro.ErroDeValidacao;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.cliente.ClienteDaInstalacao;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.PapelDaEquipe;
import br.com.confirmia.assistente.base.cliente.SessaoDaEquipe;
import br.com.confirmia.assistente.base.equipe.MembroDaEquipe;
import br.com.confirmia.assistente.base.equipe.RegistroDeAcessosDaEquipe;
import br.com.confirmia.assistente.base.equipe.RepositorioDaEquipe;
import br.com.confirmia.assistente.base.seguranca.SemSessao;
import br.com.confirmia.assistente.base.seguranca.ServicoDeToken;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.sessao.infra.RepositorioDePasses;
import jakarta.servlet.http.HttpServletRequest;

/**
 * O passe entre painéis (rotas.py:413-616, spec 09): {@code POST /api/auth/passe} emite e {@code POST /api/auth/passe/trocar}
 * troca o passe do outro lado por uma sessão daqui. O passe nunca vai para log, banco (só o jti) nem resposta de erro.
 */
@RestController
class PasseController {

	private static final Logger log = LoggerFactory.getLogger("assistente");
	/** Um passe nosso tem uns 400 bytes: o corpo do trocar nunca precisa de mais que isto. */
	static final int LIMITE_CORPO_PASSE = 4096;
	private static final Pattern CONTENT_LENGTH_VALIDO = Pattern.compile("[0-9]{1,10}");
	static final String PASSE_INVALIDO = "Passe inválido ou expirado";

	private final ServicoDePasse passe;
	private final RepositorioDePasses passes;
	private final BloqueioDeLogin bloqueio;
	private final ServicoDeToken token;
	private final ClienteDaInstalacao instalacao;
	private final RepositorioDaEquipe equipe;
	private final RegistroDeAcessosDaEquipe acessosDaEquipe;

	PasseController(ServicoDePasse passe, RepositorioDePasses passes, BloqueioDeLogin bloqueio, ServicoDeToken token, ClienteDaInstalacao instalacao,
			RepositorioDaEquipe equipe, RegistroDeAcessosDaEquipe acessosDaEquipe) {
		this.acessosDaEquipe = acessosDaEquipe;
		this.instalacao = instalacao;
		this.equipe = equipe;
		this.passe = passe;
		this.passes = passes;
		this.bloqueio = bloqueio;
		this.token = token;
	}

	/**
	 * Só a sessão do dono (o catálogo já marca a rota como master): o membro {@code dono} e fora de sessão de acesso; membro {@code equipe} e acesso a cliente
	 * (F4b) recebem {@code 403 "master"} (spec F4, D7 e D11). O corpo do pedido é ignorado.
	 */
	@PostMapping("/api/auth/passe")
	@ExigePermissao(funcao = CatalogoDePermissoes.MASTER)
	ResponseEntity<Map<String, String>> emitir(@RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		recusarSeDesligado();
		if (!sessao.dono()) {
			throw new ErroHttp(403, "Só o dono passa para o outro painel");
		}
		SessaoDaEquipe doMembro = sessao.equipe();
		if (doMembro != null && (doMembro.papel() != PapelDaEquipe.DONO || doMembro.comAcesso())) {
			throw new ErroHttp(403, CatalogoDePermissoes.MASTER);
		}
		// No fragmento: não vai ao servidor do outro lado, nem ao log do Caddy, nem ao Referer
		return semCache(Map.of("url", passe.urlDeEntrada(passe.emitir())));
	}

	@PostMapping("/api/auth/passe/trocar")
	@SemSessao
	ResponseEntity<Map<String, String>> trocar(HttpServletRequest requisicao) {
		// O passe só vale como o dono (sub "admin", no formato de sempre): confere no cliente da instalação (F2b, D10) e, com o passe aceito, a sessão que sai
		// é a do membro dono DESTA instalação (spec F4, D7). A camada da equipe se abre fora do cliente da instalação (nunca aninhada nele)
		boolean aceito = ContextoDoCliente.naRota(instalacao.id(), () -> conferirOPasse(requisicao));
		if (!aceito) {
			throw new ErroHttp(401, PASSE_INVALIDO);
		}
		Optional<MembroDaEquipe> dono = equipe.dono().filter(MembroDaEquipe::ativo);
		if (dono.isEmpty()) {
			log.warn("Passe do outro painel aceito, mas esta instalação não tem dono ativo na equipe");
			throw new ErroHttp(401, PASSE_INVALIDO);
		}
		log.info("Sessão aberta pelo passe do painel {}", passe.perfilDoOutro());
		// Um acesso do dono por outro caminho que o login: o registro do Marco Civil (spec J, D4)
		acessosDaEquipe.registrar(dono.get().id(), requisicao.getRemoteAddr());
		var emitida = token.emitir("e:" + dono.get().id(), dono.get().versaoSessao(), null);
		var resposta = new LinkedHashMap<String, String>();
		resposta.put("token", emitida.token());
		resposta.put("expira_em", emitida.expiraEm());
		return semCache(resposta);
	}

	private boolean conferirOPasse(HttpServletRequest requisicao) {
		recusarSeDesligado();
		String ip = requisicao.getRemoteAddr();
		// Antes de ler: quem já está bloqueado nem manda o corpo
		bloqueio.recusarSeBloqueado(ip, null);
		byte[] corpo = lerCorpoLimitado(requisicao);
		// Da segunda conferência do bloqueio até contar a falha, tudo numa seção só: nenhum outro pedido confere o bloqueio
		// no meio, então 30 falhas simultâneas nunca passam de 5 conferidas e 10 replays dão uma sessão
		boolean recusado = bloqueio.conferirEContar(ip, null, () -> {
			String valor = ModelosDeSessao.lerPasseIn(corpo);
			passes.expurgar();
			String motivo = passe.motivoParaRecusar(valor);
			if (motivo != null) {
				log.warn("Passe do outro painel recusado ({})", motivo);
			}
			return motivo != null;
		});
		return !recusado;
	}

	private void recusarSeDesligado() {
		if (!passe.ligado()) {
			throw new ErroHttp(404, "Not Found");
		}
	}

	private static ResponseEntity<Map<String, String>> semCache(Map<String, String> corpo) {
		return ResponseEntity.ok().header("Cache-Control", "no-store").contentType(MediaType.APPLICATION_JSON).body(corpo);
	}

	private static ErroDeValidacao corpoGrandeDemais() {
		return new ErroDeValidacao(List.of(new ErroDeCampo(List.of("body"), "corpo grande demais")));
	}

	/**
	 * O {@code ler_corpo_limitado}: o Content-Length cru confere com {@code [0-9]{1,10}} (str.isdigit aceitaria "²") e a
	 * leitura para em 4097 bytes, sem consumir o resto. O Content-Type é ignorado e nada aqui toca em parâmetros do pedido.
	 */
	private static byte[] lerCorpoLimitado(HttpServletRequest requisicao) {
		String tamanho = requisicao.getHeader("Content-Length");
		if (tamanho != null) {
			if (!CONTENT_LENGTH_VALIDO.matcher(tamanho).matches()) {
				throw new ErroDeValidacao(List.of(new ErroDeCampo(List.of("header", "content-length"),
						"Content-Length inválido")));
			}
			if (Long.parseLong(tamanho) > LIMITE_CORPO_PASSE) {
				throw corpoGrandeDemais();
			}
		}
		try {
			byte[] corpo = requisicao.getInputStream().readNBytes(LIMITE_CORPO_PASSE + 1);
			if (corpo.length > LIMITE_CORPO_PASSE) {
				throw corpoGrandeDemais();
			}
			return corpo;
		}
		catch (IOException erro) {
			throw new UncheckedIOException(erro);
		}
	}
}
