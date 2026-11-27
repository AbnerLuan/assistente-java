package br.com.confirmia.assistente.equipe;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.provisionamento.AceiteManualDaEquipe;
import br.com.confirmia.assistente.base.equipe.provisionamento.Provisionamento;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;

/**
 * A equipe cria o cliente e registra o aceite dele (spec C, C1, D8 e D12): só o membro da equipe na instalação dele (sem acesso a um cliente) as alcança, o
 * usuário do painel recebe {@code 403 "master"}. A senha temporária do primeiro usuário aparece só na resposta que a cria ({@code Cache-Control: no-store}); nunca
 * em log, na auditoria nem no banco (só o hash).
 */
@RestController
@NoPerfilAtendimento
class ClientesDaEquipeController {

	private static final String ROTA = "/api/equipe/clientes";

	private final Provisionamento provisionamento;
	private final AceiteManualDaEquipe aceiteManual;

	ClientesDaEquipeController(Provisionamento provisionamento, AceiteManualDaEquipe aceiteManual) {
		this.provisionamento = provisionamento;
		this.aceiteManual = aceiteManual;
	}

	@PostMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> criar(HttpServletRequest requisicao) {
		var erros = new Erros();
		var corpoJson = Pydantic.corpoJson(requisicao, erros);
		var corpo = corpoJson == null ? null : ModelosDaEquipe.lerCliente(corpoJson, erros, provisionamento.nichos());
		erros.lancarSeHouver();
		var novo = Objects.requireNonNull(corpo);
		var criado = provisionamento.criarPelaEquipe(novo.nome(), novo.nicho(), novo.responsavelNome(), novo.responsavelEmail());
		var saida = new LinkedHashMap<String, Object>();
		saida.put("cliente_id", criado.clienteId());
		saida.put("usuario_id", criado.usuarioId());
		saida.put("login", criado.login());
		saida.put("senha_temporaria", criado.senhaTemporaria());
		return ResponseEntity.status(HttpStatus.CREATED).header("Cache-Control", "no-store").contentType(MediaType.APPLICATION_JSON).body(saida);
	}

	@PostMapping(ROTA + "/{id}/aceites")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> aceitarPeloCliente(@PathVariable("id") String idBruto, HttpServletRequest requisicao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		var corpoJson = Pydantic.corpoJson(requisicao, erros);
		var corpo = corpoJson == null ? null : ModelosDaEquipe.lerAceiteManual(corpoJson, erros);
		erros.lancarSeHouver();
		var aceite = Objects.requireNonNull(corpo);
		aceiteManual.registrar(id, aceite.documento(), aceite.versao(), aceite.evidencia(), requisicao.getRemoteAddr(), requisicao.getHeader("User-Agent"));
		return ResponseEntity.status(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body(Map.of("ok", true));
	}
}
