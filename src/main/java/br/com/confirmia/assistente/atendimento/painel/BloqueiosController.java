package br.com.confirmia.assistente.atendimento.painel;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.atendimento.BloqueiosDeContato;
import br.com.confirmia.assistente.atendimento.Retencao;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.concorrencia.LocksDeConversa;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import br.com.confirmia.assistente.numeros.NumerosDoPerfil;
import br.com.confirmia.assistente.base.whatsapp.Jids;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Os bloqueios de contato e a exclusão por titular (rotas.py:860-911). Bloqueio, desbloqueio e exclusão são por
 * {@code (numero_id, jid)} (garantia 3). O {@code jid} nunca vai para a auditoria: só os ids do caminho.
 */
@RestController
@NoPerfilAtendimento
class BloqueiosController {

	private static final Pattern PESSOA = Pattern.compile("[0-9]+@s\\.whatsapp\\.net");

	private final BloqueiosDeContato bloqueios;
	private final Retencao retencao;
	private final LocksDeConversa locks;
	private final NumerosDoPerfil doPerfil;

	BloqueiosController(BloqueiosDeContato bloqueios, Retencao retencao, LocksDeConversa locks, NumerosDoPerfil doPerfil) {
		this.bloqueios = bloqueios;
		this.retencao = retencao;
		this.locks = locks;
		this.doPerfil = doPerfil;
	}

	private static long idDoCaminho(String bruto) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "numero_id", bruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		return id;
	}

	/** {@code _jid_de_pessoa}: o jid normalizado, e só de um contato (nada de grupo, @lid nem broadcast). */
	private static String jidDePessoa(String jid, String oQue) {
		String normalizado = Jids.normalizar(jid);
		if (!PESSOA.matcher(normalizado).matches()) {
			throw new ErroHttp(422, oQue + " é de um contato (<número>@s.whatsapp.net), não de um grupo");
		}
		return normalizado;
	}

	private static Map<String, Object> saida(BloqueiosDeContato.Bloqueio b) {
		var m = new LinkedHashMap<String, Object>();
		m.put("numero_id", b.numeroId());
		m.put("jid", b.jid());
		m.put("motivo", b.motivo());
		m.put("criado_em", b.criadoEm());
		return m;
	}

	@GetMapping("/api/atendimento/numeros/{numero_id}/bloqueios")
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_bloqueios", nivel = "ver")
	List<Map<String, Object>> listar(@PathVariable("numero_id") String idBruto) {
		long id = idDoCaminho(idBruto);
		doPerfil.numeroExistente(id);
		var saida = new ArrayList<Map<String, Object>>();
		bloqueios.listarBloqueios(id).forEach(b -> saida.add(saida(b)));
		return saida;
	}

	/** A conversa do contato neste número, se existir, vai para 'silenciada'. */
	@PostMapping("/api/atendimento/numeros/{numero_id}/bloqueios")
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_bloqueios", nivel = "editar")
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> bloquear(@PathVariable("numero_id") String idBruto, HttpServletRequest requisicao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "numero_id", idBruto, 1, Long.MAX_VALUE);
		var corpo = ModelosDoPainel.lerBloqueioIn(Pydantic.corpoJson(requisicao, erros), erros);
		erros.lancarSeHouver();
		doPerfil.numeroExistente(id);
		String motivo = corpo.motivo() == null || corpo.motivo().isEmpty() ? null : corpo.motivo();
		var bloqueio = bloqueios.bloquear(id, jidDePessoa(corpo.jid(), "Bloqueio"), motivo);
		return ResponseEntity.status(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body(saida(bloqueio));
	}

	/** A conversa silenciada do contato vai para 'humano' (nunca direto para 'ia'). */
	@DeleteMapping("/api/atendimento/numeros/{numero_id}/bloqueios/{jid}")
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_bloqueios", nivel = "editar")
	Map<String, Object> desbloquear(@PathVariable("numero_id") String idBruto, @PathVariable("jid") String jid) {
		long id = idDoCaminho(idBruto);
		doPerfil.numeroExistente(id);
		if (!bloqueios.desbloquear(id, jidDePessoa(jid, "Bloqueio"))) {
			throw new ErroHttp(404, "Contato não está bloqueado neste número");
		}
		return Map.of("ok", true);
	}

	/**
	 * Apaga tudo o que o bot guarda do cliente neste número (o mesmo cliente em outro número fica). O bloqueio, se houver, é
	 * mantido. Não alcança a Evolution nem o grupo interno.
	 */
	@DeleteMapping("/api/atendimento/contatos/{numero_id}/{jid}")
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_exclusao", nivel = "editar")
	Map<String, Long> apagarContato(@PathVariable("numero_id") String idBruto, @PathVariable("jid") String jidBruto) {
		long id = idDoCaminho(idBruto);
		doPerfil.numeroExistente(id);
		String jid = jidDePessoa(jidBruto, "A exclusão de dados");
		// Sob o lock, sem prazo: nenhuma mensagem do webhook nem envio do agendador grava no meio da exclusão
		return locks.comLock(id, jid, () -> retencao.apagarTitular(id, jid));
	}
}
