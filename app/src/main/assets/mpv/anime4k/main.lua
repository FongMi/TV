local mp = require 'mp'
local directory = mp.get_script_directory()
local function preset(size, last_size)
    return {
        'Anime4K_Clamp_Highlights.glsl',
        'Anime4K_Restore_CNN_' .. size .. '.glsl',
        'Anime4K_Upscale_CNN_x2_' .. size .. '.glsl',
        'Anime4K_AutoDownscalePre_x2.glsl',
        'Anime4K_AutoDownscalePre_x4.glsl',
        'Anime4K_Upscale_CNN_x2_' .. last_size .. '.glsl',
    }
end

local presets = {fast = preset('M', 'S'), hq = preset('VL', 'M')}
local owned = {}
for _, shaders in pairs(presets) do
    for i, file in ipairs(shaders) do
        local path = directory .. '/' .. file
        shaders[i] = path
        owned[path] = true
    end
end

local mode = 'off'
local revision = 0

local function update()
    local vo = mp.get_property('current-vo')
    local gamma = mp.get_property('video-params/gamma')
    local shaders = presets[mode]
    local active = shaders and (vo == 'gpu' or vo == 'gpu-next') and gamma and gamma ~= 'pq' and gamma ~= 'hlg'
    local previous = mp.get_property_native('glsl-shaders', {})
    local next = {}
    for _, path in ipairs(previous) do
        if not owned[path] and (path ~= '' or not active) then next[#next + 1] = path end
    end
    if active then
        for _, path in ipairs(shaders) do next[#next + 1] = path end
    end
    if #next == #previous and table.concat(next, '\0') == table.concat(previous, '\0') then return true end
    if #next == 0 then return mp.set_property('glsl-shaders', '') end
    return mp.set_property_native('glsl-shaders', next)
end

local function publish(err)
    mp.set_property_native('user-data/tv-anime4k', {revision = revision, mode = mode, error = err or ''})
end

local function select_mode(value)
    local before = mode
    mode = value
    local ok, err = update()
    if not ok then mode = before end
    revision = revision + 1
    publish(err)
end

local function on_video_output_changed()
    local ok, err = update()
    if not ok then mp.msg.error(err) end
end

mp.add_key_binding(nil, 'fast', function() select_mode('fast') end)
mp.add_key_binding(nil, 'hq', function() select_mode('hq') end)
mp.add_key_binding(nil, 'off', function() select_mode('off') end)
mp.observe_property('current-vo', 'string', on_video_output_changed)
mp.observe_property('video-params/gamma', 'string', on_video_output_changed)
mp.register_event('file-loaded', on_video_output_changed)
mp.register_event('shutdown', function()
    mode = 'off'
    update()
    mp.del_property('user-data/tv-anime4k')
end)
publish()
