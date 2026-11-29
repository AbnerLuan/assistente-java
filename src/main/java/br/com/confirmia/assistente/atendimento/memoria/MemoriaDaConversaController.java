package br.com.confirmia.assistente.atendimento.memoria;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.atendimento.ConversaDoModulo;
import br.com.confirmia.assistente.atendimento.painel.infra.ConsultaDoPainel;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;

/**
 * A memória do contato no painel da conversa (spec M, M2): ver, corrigir o "sobre" e o resumo, adicionar, corrigir e apagar fatos, e apagar tudo. Tudo por {@code conversa_id}
 * da conversa do atendimento (a de outro cliente não existe para a sessão: RLS, garantia 2). Ler e apagar valem com a chave geral desligada; escrever, não (404).
 * Texto sensível: 422 no campo.
 */
@RestController
@NoPerfilAtendimento
class MemoriaDaConversaController {

	private static final String ROTA = "/api/atendimento/conversas/{conversa_id}/memoria";
	private static final long MAIOR_ID = Long.MAX_VALUE;

	private final MemoriaDoContato memoria;
	private final ConsultaDoPainel consulta;

	MemoriaDaConversaController(MemoriaDoContato memoria, ConsultaDoPainel consulta) {
		this.memoria = memoria;
		this.consulta = consulta;
	}

	private static Map<String, Object> saida(MemoriaDoContato.Memoria m) {
		var s = new LinkedHashMap<String, Object>();
		s.put("chave_ativa", m.chaveAtiva());
		s.put("lembrar", m.lembrar());
		s.put("nome_preferido", m.nomePreferido());
		s.put("sobre", m.sobre());
		s.put("resumo", m.resumo());
		s.put("atualizado_em", m.atualizadoEm());
		var fatos = new ArrayList<Map<String, Object>>();
		m.fatos().forEach(f -> fatos.add(fato(f)));
		s.put("fatos", fatos);
		return s;
	}

	private static Map<String, Object> fato(MemoriaDoContato.FatoVisto f) {
		var s = new LinkedHashMap<String, Object>();
		s.put("id", f.id());
		s.put("texto", f.texto());
		s.put("origem", f.origem());
		s.put("criado_em", f.criadoEm());
		s.put("atualizado_em", f.atualizadoEm());
		return s;
	}

	private ConversaDoModulo conversa(long id) {
		ConversaDoModulo conversa = consulta.conversaParaEnvio(id);
		if (conversa == null) {
			throw new ErroHttp(404, ConsultaDoPainel.NAO_ENCONTRADA);
		}
		return conversa;
	}

	@GetMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_conversas", nivel = "ver")
	Map<String, Object> ver(@PathVariable("conversa_id") String idBruto) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "conversa_id", idBruto, 1, MAIOR_ID);
		erros.lancarSeHouver();
		return saida(memoria.ver(id, conversa(id).numeroId()));
	}

	@PutMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_conversas", nivel = "editar")
	@ComCorpoJson
	Map<String, Object> editar(@PathVariable("conversa_id") String idBruto, HttpServletRequest requisicao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "conversa_id", idBruto, 1, MAIOR_ID);
		JsonNode corpo = Pydantic.objeto(erros, Pydantic.loc("body"), Pydantic.corpoJson(requisicao, erros));
		String nome = null;
		String sobre = null;
		String resumo = null;
		if (corpo != null) {
			Pydantic.extraProibido(erros, Pydantic.loc("body"), corpo, Set.of("nome_preferido", "sobre", "resumo"));
			if (corpo.has("nome_preferido")) {
				nome = Pydantic.texto(erros, Pydantic.loc("body", "nome_preferido"), corpo.get("nome_preferido"), true, null, 40, null);
			}
			if (corpo.has("sobre")) {
				sobre = Pydantic.texto(erros, Pydantic.loc("body", "sobre"), corpo.get("sobre"), true, null, PropriedadesDaMemoria.MAXIMO_DO_TEXTO, null);
			}
			if (corpo.has("resumo")) {
				resumo = Pydantic.texto(erros, Pydantic.loc("body", "resumo"), corpo.get("resumo"), true, null, PropriedadesDaMemoria.MAXIMO_DO_TEXTO, null);
			}
			if (!corpo.has("nome_preferido") && !corpo.has("sobre") && !corpo.has("resumo") && erros.tamanho() == 0) {
				erros.adicionar(Pydantic.loc("body"), "Informe nome_preferido, sobre ou resumo");
			}
		}
		erros.lancarSeHouver();
		long numero = conversa(id).numeroId();
		try {
			memoria.editarContato(id, nome, sobre, resumo);
		}
		catch (MemoriaDoContato.Invalido invalido) {
			erros.adicionar(Pydantic.loc("body", nome != null ? "nome_preferido" : sobre != null ? "sobre" : "resumo"), invalido.mensagem());
		}
		catch (MemoriaDoContato.Desligada desligada) {
			throw new ErroHttp(404, MemoriaDoContato.DESLIGADA);
		}
		erros.lancarSeHouver();
		return saida(memoria.ver(id, numero));
	}

	@DeleteMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_conversas", nivel = "editar")
	Map<String, Object> apagarTudo(@PathVariable("conversa_id") String idBruto) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "conversa_id", idBruto, 1, MAIOR_ID);
		erros.lancarSeHouver();
		conversa(id);
		memoria.apagarTudo(id);
		return Map.of("ok", true);
	}

	@PostMapping(ROTA + "/fatos")
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_conversas", nivel = "editar")
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> adicionarFato(@PathVariable("conversa_id") String idBruto, HttpServletRequest requisicao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "conversa_id", idBruto, 1, MAIOR_ID);
		String texto = textoDoFato(erros, requisicao);
		erros.lancarSeHouver();
		conversa(id);
		try {
			var fato = memoria.adicionarFato(id, texto);
			return ResponseEntity.status(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body(fato(fato));
		}
		catch (MemoriaDoContato.Invalido invalido) {
			erros.adicionar(Pydantic.loc("body", "texto"), invalido.mensagem());
		}
		catch (MemoriaDoContato.Cheia cheia) {
			throw new ErroHttp(409, MemoriaDoContato.Cheia.MENSAGEM);
		}
		catch (MemoriaDoContato.Desligada desligada) {
			throw new ErroHttp(404, MemoriaDoContato.DESLIGADA);
		}
		erros.lancarSeHouver();
		throw new IllegalStateException("inalcançável");
	}

	@PutMapping(ROTA + "/fatos/{fato_id}")
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_conversas", nivel = "editar")
	@ComCorpoJson
	Map<String, Object> corrigirFato(@PathVariable("conversa_id") String idBruto, @PathVariable("fato_id") String fatoBruto, HttpServletRequest requisicao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "conversa_id", idBruto, 1, MAIOR_ID);
		Long fatoId = Pydantic.inteiroDoCaminho(erros, "fato_id", fatoBruto, 1, MAIOR_ID);
		String texto = textoDoFato(erros, requisicao);
		erros.lancarSeHouver();
		conversa(id);
		try {
			return fato(memoria.atualizarFato(id, fatoId, texto));
		}
		catch (MemoriaDoContato.Invalido invalido) {
			erros.adicionar(Pydantic.loc("body", "texto"), invalido.mensagem());
		}
		catch (MemoriaDoContato.FatoInexistente inexistente) {
			throw new ErroHttp(404, MemoriaDoContato.FATO_INEXISTENTE);
		}
		catch (MemoriaDoContato.Desligada desligada) {
			throw new ErroHttp(404, MemoriaDoContato.DESLIGADA);
		}
		erros.lancarSeHouver();
		throw new IllegalStateException("inalcançável");
	}

	@DeleteMapping(ROTA + "/fatos/{fato_id}")
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_conversas", nivel = "editar")
	Map<String, Object> apagarFato(@PathVariable("conversa_id") String idBruto, @PathVariable("fato_id") String fatoBruto) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "conversa_id", idBruto, 1, MAIOR_ID);
		Long fatoId = Pydantic.inteiroDoCaminho(erros, "fato_id", fatoBruto, 1, MAIOR_ID);
		erros.lancarSeHouver();
		conversa(id);
		try {
			memoria.apagarFato(id, fatoId);
		}
		catch (MemoriaDoContato.FatoInexistente inexistente) {
			throw new ErroHttp(404, MemoriaDoContato.FATO_INEXISTENTE);
		}
		return Map.of("ok", true);
	}

	private static String textoDoFato(Erros erros, HttpServletRequest requisicao) {
		JsonNode corpo = Pydantic.objeto(erros, Pydantic.loc("body"), Pydantic.corpoJson(requisicao, erros));
		String texto = "";
		if (corpo != null) {
			Pydantic.extraProibido(erros, Pydantic.loc("body"), corpo, Set.of("texto"));
			if (!corpo.has("texto")) {
				Pydantic.faltando(erros, Pydantic.loc("body", "texto"));
			}
			else {
				texto = Pydantic.texto(erros, Pydantic.loc("body", "texto"), corpo.get("texto"), true, 1, 200, null);
			}
		}
		return texto == null ? "" : texto;
	}
}
