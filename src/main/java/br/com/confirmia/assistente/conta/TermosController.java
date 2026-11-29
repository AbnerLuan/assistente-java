package br.com.confirmia.assistente.conta;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.seguranca.SemSessao;
import br.com.confirmia.assistente.base.seguranca.ServicoDeToken;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import br.com.confirmia.assistente.base.termos.DocumentosVigentes;
import br.com.confirmia.assistente.base.termos.RegistroDeAceites;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Os termos vigentes e o texto de cada versão (spec C, C1, D8). Públicos: quem ainda não tem conta precisa lê-los antes de aceitar. O texto de uma versão anterior à vigente só
 * é servido ao cliente que a aceitou (spec Z, N1).
 */
@RestController
@NoPerfilAtendimento
class TermosController {

	private static final MediaType MARKDOWN = MediaType.parseMediaType("text/markdown;charset=UTF-8");

	private final DocumentosVigentes termos;
	private final ServicoDeToken token;
	private final RegistroDeAceites aceites;

	TermosController(DocumentosVigentes termos, ServicoDeToken token, RegistroDeAceites aceites) {
		this.termos = termos;
		this.token = token;
		this.aceites = aceites;
	}

	@GetMapping("/api/conta/termos")
	@SoNoAtendimento
	@SemSessao
	List<Map<String, Object>> listar() {
		return termos.vigentes().stream().map(d -> {
			var item = new LinkedHashMap<String, Object>();
			item.put("documento", d.codigo());
			item.put("titulo", d.titulo());
			item.put("versao", d.versao());
			item.put("sha256", d.sha256());
			item.put("exige_novo_aceite", d.exigeNovoAceite());
			return (Map<String, Object>) item;
		}).toList();
	}

	@GetMapping("/api/conta/termos/{documento}/{versao}")
	@SoNoAtendimento
	@SemSessao
	ResponseEntity<String> texto(@PathVariable("documento") String documento, @PathVariable("versao") String versao, HttpServletRequest requisicao) {
		// Spec Z, N1: a versão vigente é pública; uma anterior só é lida pelo cliente que a aceitou. Todo o resto é o mesmo 404 de versão que não existe
		if (!ehAVigente(documento, versao) && !aceitouEstaVersao(requisicao.getHeader("Authorization"), documento, versao)) {
			throw new ErroHttp(404, "Not Found");
		}
		String texto = termos.texto(documento, versao).orElseThrow(() -> new ErroHttp(404, "Not Found"));
		return ResponseEntity.ok().contentType(MARKDOWN).body(texto);
	}

	private boolean ehAVigente(String documento, String versao) {
		return termos.vigente(documento).filter(d -> d.versao().equals(versao)).isPresent();
	}

	/** A rota é sem sessão, mas o filtro já ligou o cliente de um token válido: só usuário de cliente (nunca a equipe) com o aceite registrado daquela versão. */
	private boolean aceitouEstaVersao(String autorizacao, String documento, String versao) {
		if (autorizacao == null) {
			return false;
		}
		Sessao sessao;
		try {
			sessao = token.sessaoDoCabecalho(autorizacao);
		}
		catch (ErroHttp semSessao) {
			return false;
		}
		if (sessao.dono() || sessao.daEquipe()) {
			return false;
		}
		return aceites.doCliente().stream().anyMatch(a -> a.documento().equals(documento) && a.versao().equals(versao));
	}
}
